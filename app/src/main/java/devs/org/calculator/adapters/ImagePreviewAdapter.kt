package devs.org.calculator.adapters

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.AsyncListDiffer
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.google.android.material.slider.Slider
import devs.org.calculator.R
import devs.org.calculator.database.AppDatabase
import devs.org.calculator.database.HiddenFileRepository
import devs.org.calculator.databinding.ViewpagerItemsBinding
import devs.org.calculator.utils.FileManager
import devs.org.calculator.utils.SecurityUtils.getDecryptedPreviewFile
import devs.org.calculator.utils.SecurityUtils.getUriForPreviewFile
import devs.org.calculator.utils.TelegramAnimations
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class ImagePreviewAdapter(
    private val context: Context,
    private var lifecycleOwner: LifecycleOwner,
    private val onToggleControls: () -> Unit,
    private val onFullscreenClick: (() -> Unit)? = null,
    private val isViewOnly: Boolean = false
) : RecyclerView.Adapter<ImagePreviewAdapter.ImageViewHolder>() {

    private val differ = AsyncListDiffer(this, FileDiffCallback())
    private var currentPlayingPosition = -1
    private var currentViewHolder: ImageViewHolder? = null
    private var areControlsVisible = true
    private var activePosition = 0
    private val attachedHolders = mutableSetOf<ImageViewHolder>()
    private val allHolders = mutableSetOf<ImageViewHolder>()
    private val hiddenFileRepository: HiddenFileRepository by lazy {
        HiddenFileRepository(AppDatabase.getDatabase(context).hiddenFileDao())
    }

    init {
        setHasStableIds(true)
    }

    var images: List<File>
        get() = differ.currentList
        set(value) = submitFiles(value)

    fun submitFiles(newFiles: List<File>, onCommit: (() -> Unit)? = null) {
        differ.submitList(ArrayList(newFiles)) {
            onCommit?.invoke()
        }
    }

    override fun getItemId(position: Int): Long {
        return if (position in 0 until images.size) {
            images[position].absolutePath.hashCode().toLong()
        } else {
            RecyclerView.NO_ID
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ImageViewHolder {
        val binding = ViewpagerItemsBinding.inflate(LayoutInflater.from(context), parent, false)
        return ImageViewHolder(binding).also { allHolders.add(it) }
    }

    override fun onBindViewHolder(holder: ImageViewHolder, position: Int) {
        val imageUrl = images[position]
        val fileType = FileManager.getFileType(imageUrl)
        holder.bind(imageUrl, position, fileType)
    }

    override fun getItemCount(): Int = images.size

    private fun stopAndResetCurrentAudio() {
        currentViewHolder?.stopAndResetAudio()
        currentPlayingPosition = -1
        currentViewHolder = null
    }

    inner class ImageViewHolder(private val binding: ViewpagerItemsBinding) : RecyclerView.ViewHolder(binding.root) {

        private var seekHandler = Handler(Looper.getMainLooper())
        private var seekRunnable: Runnable? = null
        private var mediaPlayer: MediaPlayer? = null
        private var audioMediaDataSource: android.media.MediaDataSource? = null
        private var isMediaPlayerPrepared = false
        private var isPlaying = false
        private var currentPosition = 0
        private var boundFilePath: String? = null
        private var bindJob: kotlinx.coroutines.Job? = null
        private var tempDecryptedFile: File? = null

        private var videoMediaPlayer: MediaPlayer? = null
        private var isVideoPrepared = false
        private var isVideoItem = false
        private var isVideoPlayingRequested = false
        private var isVideoMuted = false
        private var currentVideoSpeed = 1.0f
        private val speedOptions = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        private var isUserSeekingVideo = false
        private val videoProgressHandler = Handler(Looper.getMainLooper())
        private var videoProgressRunnable: Runnable? = null
        private var lastSystemBottomInset = 0

        private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onToggleControls()
                return true
            }
        })

        init {
            binding.root.setOnClickListener {
                onToggleControls()
            }

            @android.annotation.SuppressLint("ClickableViewAccessibility")
            binding.imageView.setOnTouchListener { _, event ->
                gestureDetector.onTouchEvent(event)
                false
            }

            @android.annotation.SuppressLint("ClickableViewAccessibility")
            binding.videoView.setOnTouchListener { _, event ->
                gestureDetector.onTouchEvent(event)
                false
            }

            binding.audioBg.setOnClickListener {
                onToggleControls()
            }

            binding.btnFullscreen.setOnClickListener {
                onFullscreenClick?.invoke()
            }

            binding.audioSeekBar.addOnChangeListener { _, value, fromUser ->
                if (fromUser && mediaPlayer != null && isMediaPlayerPrepared) {
                    mediaPlayer?.seekTo(value.toInt())
                }
            }

            setupCustomVideoControls()
        }

        fun bind(file: File, position: Int, decryptedFileType: FileManager.FileType) {
            currentPosition = position
            boundFilePath = file.absolutePath
            bindJob?.cancel()

            releaseMediaPlayer()
            releaseVideoPlayer()
            resetAudioUI()
            cleanupTempFile()

            val showInitialLoader = decryptedFileType == FileManager.FileType.VIDEO ||
                file.name.endsWith(FileManager.ENCRYPTED_EXTENSION)
            binding.videoLoadingIndicator.visibility = if (showInitialLoader) View.VISIBLE else View.GONE
            if (showInitialLoader) {
                binding.videoView.visibility = View.GONE
                binding.imageView.visibility = View.GONE
                binding.audioBg.visibility = View.GONE
            }

            bindJob = lifecycleOwner.lifecycleScope.launch {
                try {
                    val hiddenFile = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        hiddenFileRepository.getHiddenFileByPath(file.absolutePath)
                    }
                    val isEncrypted = hiddenFile?.isEncrypted ?: file.name.endsWith(FileManager.ENCRYPTED_EXTENSION)
                    if (isEncrypted) {
                        // In-memory fast path for encrypted images (zero plaintext written to disk)
                        val maybeImageType = hiddenFile?.fileType ?: decryptedFileType
                        if (maybeImageType == FileManager.FileType.IMAGE) {
                            val imageBytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                devs.org.calculator.utils.SecurityUtils.decryptBytesToMemory(context, file)
                            }
                            if (boundFilePath != file.absolutePath) return@launch
                            if (imageBytes != null) {
                                isVideoItem = false
                                binding.videoLoadingIndicator.visibility = View.GONE
                                binding.imageView.visibility = View.VISIBLE
                                binding.videoView.visibility = View.GONE
                                binding.audioBg.visibility = View.GONE
                                binding.btnFullscreen.visibility = View.GONE
                                binding.videoControlsOverlay.visibility = View.GONE
                                val isGif = FileManager.isGifFile(
                                    file = file,
                                    displayName = hiddenFile?.fileName,
                                    extensionOverride = hiddenFile?.originalExtension
                                )
                                loadImageIntoView(
                                    model = imageBytes,
                                    isGif = isGif,
                                    skipDiskCache = true
                                )
                                return@launch
                            }
                        }

                        // In-memory streaming fast path for encrypted audio / voice memos (zero disk plaintext)
                        if (maybeImageType == FileManager.FileType.AUDIO) {
                            val ds = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                devs.org.calculator.utils.SecurityUtils.openEncryptedMediaDataSource(context, file)
                            }
                            if (boundFilePath != file.absolutePath) {
                                try { ds?.close() } catch (_: Exception) {}
                                return@launch
                            }
                            if (ds != null) {
                                isVideoItem = false
                                binding.videoLoadingIndicator.visibility = View.GONE
                                binding.imageView.visibility = View.GONE
                                binding.audioBg.visibility = View.VISIBLE
                                binding.videoView.visibility = View.GONE
                                binding.btnFullscreen.visibility = View.GONE
                                binding.videoControlsOverlay.visibility = View.GONE
                                binding.audioTitle.text = hiddenFile?.fileName ?: file.name
                                setupAudioPlayerFromDataSource(ds)
                                setupPlaybackControls()
                                return@launch
                            }
                        }

                        val (resolvedType, decrypted) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            if (hiddenFile != null) {
                                hiddenFile.fileType to getDecryptedPreviewFile(context, hiddenFile)
                            } else {
                                val headerMeta = devs.org.calculator.utils.SecurityUtils.readMetadataFromEncryptedFile(context, file)
                                val ext = headerMeta?.originalExtension?.takeIf { it.isNotBlank() } ?: ""
                                val cacheFile = File(context.cacheDir, "preview_${System.currentTimeMillis()}$ext")
                                val ok = devs.org.calculator.utils.SecurityUtils.decryptFile(context, file, cacheFile)
                                val type = headerMeta?.fileType ?: decryptedFileType
                                type to (if (ok && cacheFile.exists() && cacheFile.length() > 0) cacheFile else null)
                            }
                        }
                        if (boundFilePath != file.absolutePath) {
                            if (decrypted != null && decrypted.parentFile == context.cacheDir) {
                                decrypted.delete()
                            }
                            return@launch
                        }
                        tempDecryptedFile = decrypted
                        if (tempDecryptedFile != null && tempDecryptedFile!!.exists() && tempDecryptedFile!!.length() > 0) {
                            displayFile(tempDecryptedFile!!, resolvedType, true)
                        } else {
                            Log.e("ImagePreviewAdapter",
                                context.getString(
                                    R.string.failed_to_get_decrypted_preview_file_for_path,
                                    file.absolutePath
                                ))
                            showEncryptedError()
                        }
                    } else {
                        if (boundFilePath != file.absolutePath) return@launch
                        displayFile(file, decryptedFileType, false)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (boundFilePath == file.absolutePath) {
                        Log.e("ImagePreviewAdapter", context.getString(R.string.error_in_bind, e.message))
                        displayFile(file, decryptedFileType, false)
                    }
                }
            }
        }

        private fun displayFile(file: File, fileType: FileManager.FileType, isEncrypted: Boolean = false) {
            try {
                val uri = if (isEncrypted) {
                    getUriForPreviewFile(context, file)
                } else {
                    Uri.fromFile(file)
                }

                if (uri == null) {
                    Log.e("ImagePreviewAdapter",
                        context.getString(R.string.failed_to_get_uri_for_file, file.absolutePath))
                    showEncryptedError()
                    return
                }

                when (fileType) {
                    FileManager.FileType.VIDEO -> {
                        isVideoItem = true
                        isVideoPrepared = false
                        isVideoPlayingRequested = false
                        isVideoMuted = false
                        currentVideoSpeed = 1.0f
                        binding.imageView.visibility = View.GONE
                        binding.audioBg.visibility = View.GONE
                        binding.btnFullscreen.visibility = View.GONE
                        binding.videoView.visibility = View.VISIBLE
                        binding.videoLoadingIndicator.visibility = View.VISIBLE
                        binding.videoCenterControls.visibility = View.GONE
                        binding.videoSpeedBtn.text = "1x"
                        binding.videoMuteBtn.setImageResource(R.drawable.ic_volume_up)
                        binding.videoCurrentTime.text = formatTime(0)
                        binding.videoTotalTime.text = formatTime(0)
                        binding.videoSeekBar.valueFrom = 0f
                        binding.videoSeekBar.valueTo = 100f
                        binding.videoSeekBar.value = 0f
                        val isActivePage = currentPosition == activePosition
                        updateVideoPlayPauseIcons(playing = isActivePage)
                        applyControlsVisibility(areControlsVisible, animate = false)

                        binding.videoView.setOnPreparedListener { mp ->
                            videoMediaPlayer = mp
                            isVideoPrepared = true
                            fitVideoToContainer(mp.videoWidth, mp.videoHeight)
                            val vol = if (isVideoMuted) 0f else 1f
                            mp.setVolume(vol, vol)

                            val duration = binding.videoView.duration.coerceAtLeast(1)
                            binding.videoSeekBar.valueFrom = 0f
                            binding.videoSeekBar.valueTo = duration.toFloat()
                            binding.videoSeekBar.value = 0f
                            binding.videoTotalTime.text = formatTime(duration)
                            binding.videoCurrentTime.text = formatTime(0)

                            mp.setOnInfoListener { _, what, _ ->
                                when (what) {
                                    MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START,
                                    MediaPlayer.MEDIA_INFO_BUFFERING_END -> {
                                        binding.videoLoadingIndicator.visibility = View.GONE
                                        binding.videoCenterControls.visibility = View.VISIBLE
                                    }
                                    MediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                                        binding.videoLoadingIndicator.visibility = View.VISIBLE
                                        binding.videoCenterControls.visibility = View.GONE
                                    }
                                }
                                false
                            }

                            if (currentPosition == activePosition) {
                                isVideoPlayingRequested = true
                                binding.videoView.start()
                                applyVideoPlaybackParams()
                                updateVideoPlayPauseIcons(playing = true)
                                startVideoProgressUpdater()
                                binding.videoLoadingIndicator.visibility = View.GONE
                                binding.videoCenterControls.visibility = View.VISIBLE
                            } else {
                                isVideoPlayingRequested = false
                                binding.videoView.seekTo(1)
                                updateVideoPlayPauseIcons(playing = false)
                                binding.videoLoadingIndicator.visibility = View.GONE
                                binding.videoCenterControls.visibility = View.VISIBLE
                            }
                        }
                        binding.videoView.setOnErrorListener { _, _, _ ->
                            isVideoPrepared = false
                            isVideoPlayingRequested = false
                            binding.videoLoadingIndicator.visibility = View.GONE
                            binding.videoCenterControls.visibility = View.VISIBLE
                            stopVideoProgressUpdater()
                            updateVideoPlayPauseIcons(playing = false)
                            false
                        }
                        binding.videoView.setOnCompletionListener {
                            isVideoPlayingRequested = false
                            stopVideoProgressUpdater()
                            val duration = binding.videoView.duration.coerceAtLeast(0)
                            if (duration > 0) {
                                binding.videoSeekBar.value = duration.toFloat()
                                binding.videoCurrentTime.text = formatTime(duration)
                            }
                            updateVideoPlayPauseIcons(playing = false)
                        }
                        binding.videoView.setVideoURI(uri)
                        if (isActivePage) {
                            isVideoPlayingRequested = true
                            binding.videoView.start()
                        }
                    }
                    FileManager.FileType.IMAGE -> {
                        isVideoItem = false
                        binding.videoLoadingIndicator.visibility = View.GONE
                        binding.imageView.visibility = View.VISIBLE
                        binding.videoView.visibility = View.GONE
                        binding.audioBg.visibility = View.GONE
                        binding.btnFullscreen.visibility = View.GONE
                        binding.videoControlsOverlay.visibility = View.GONE
                        val isGif = FileManager.isGifFile(file)
                        loadImageIntoView(
                            model = uri,
                            isGif = isGif,
                            skipDiskCache = isEncrypted
                        )
                    }
                    FileManager.FileType.AUDIO -> {
                        isVideoItem = false
                        binding.videoLoadingIndicator.visibility = View.GONE
                        val audioFile: File? = if (isEncrypted) {
                            getFileFromUri(context, uri)
                        } else {
                            file
                        }
                        if (audioFile == null) {
                            Log.e("ImagePreviewAdapter",
                                context.getString(R.string.failed_to_get_audio_file_from_uri))
                            showEncryptedError()
                            return
                        }
                        binding.imageView.visibility = View.GONE
                        binding.audioBg.visibility = View.VISIBLE
                        binding.videoView.visibility = View.GONE
                        binding.btnFullscreen.visibility = View.GONE
                        binding.videoControlsOverlay.visibility = View.GONE
                        binding.audioTitle.text = file.name

                        setupAudioPlayer(audioFile)
                        setupPlaybackControls()
                    }
                    else -> {
                        isVideoItem = false
                        binding.videoLoadingIndicator.visibility = View.GONE
                        binding.imageView.visibility = View.VISIBLE
                        binding.audioBg.visibility = View.GONE
                        binding.videoView.visibility = View.GONE
                        binding.btnFullscreen.visibility = View.GONE
                        binding.videoControlsOverlay.visibility = View.GONE
                        Glide.with(context)
                            .load(uri)
                            .override(2048, 2048)
                            .fitCenter()
                            .error(R.drawable.ic_file)
                            .into(binding.imageView)
                    }
                }
            } catch (e: Exception) {
                Log.e("ImagePreviewAdapter",
                    context.getString(R.string.error_displaying_file_path, e.message))
                showEncryptedError()
            }
        }

        private fun loadImageIntoView(
            model: Any,
            isGif: Boolean,
            skipDiskCache: Boolean
        ) {
            if (isGif) {
                val request = Glide.with(context)
                    .asGif()
                    .load(model)
                    .fitCenter()
                    .error(R.drawable.ic_file)
                if (skipDiskCache) {
                    request.diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.NONE)
                }
                request.into(binding.imageView)
            } else {
                val request = Glide.with(context)
                    .load(model)
                    .override(2048, 2048)
                    .fitCenter()
                    .error(R.drawable.ic_file)
                if (skipDiskCache) {
                    request.diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.NONE)
                }
                request.into(binding.imageView)
            }
        }

        fun getFileFromUri(context: Context, uri: Uri): File? {
            return try {
                val inputStream = context.contentResolver.openInputStream(uri) ?: return null
                cleanupTempFile()
                val tempFile = File.createTempFile("temp_audio", null, context.cacheDir)
                inputStream.use { input ->
                    tempFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                tempDecryptedFile = tempFile
                tempFile
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }

        private fun showEncryptedError() {
            binding.videoLoadingIndicator.visibility = View.GONE
            binding.imageView.visibility = View.VISIBLE
            binding.videoView.visibility = View.GONE
            binding.audioBg.visibility = View.GONE
            binding.btnFullscreen.visibility = View.GONE
            binding.imageView.setImageResource(R.drawable.encrypted)
        }

        fun cleanupTempFile() {
            tempDecryptedFile?.let { file ->
                try {
                    if (file.parentFile == context.cacheDir && file.exists()) {
                        file.delete()
                    }
                } catch (_: Exception) {}
            }
            tempDecryptedFile = null
        }

        private fun resetAudioUI() {
            binding.playPause.setImageResource(R.drawable.play)
            binding.audioSeekBar.value = 0f
            binding.audioSeekBar.valueTo = 100f
            seekRunnable?.let { seekHandler.removeCallbacks(it) }
        }

        private fun setupAudioPlayerFromDataSource(dataSource: android.media.MediaDataSource) {
            releaseMediaPlayer()
            audioMediaDataSource = dataSource
            try {
                mediaPlayer = MediaPlayer().apply {
                    setDataSource(dataSource)
                    setOnPreparedListener { mp ->
                        binding.audioSeekBar.valueTo = mp.duration.coerceAtLeast(1).toFloat()
                        binding.audioSeekBar.value = 0f
                        setupSeekBar()
                        isMediaPlayerPrepared = true
                    }
                    setOnCompletionListener {
                        stopAndResetAudio()
                    }
                    setOnErrorListener { _, _, _ ->
                        releaseMediaPlayer()
                        true
                    }
                    prepareAsync()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                releaseMediaPlayer()
            }
        }

        private fun setupAudioPlayer(file: File) {
            try {
                mediaPlayer = MediaPlayer().apply {
                    setDataSource(file.absolutePath)
                    setOnPreparedListener { mp ->
                        binding.audioSeekBar.valueTo = mp.duration.coerceAtLeast(1).toFloat()
                        binding.audioSeekBar.value = 0f
                        setupSeekBar()
                        isMediaPlayerPrepared = true
                    }
                    setOnCompletionListener {
                        stopAndResetAudio()
                    }
                    setOnErrorListener { _, _, _ ->
                        releaseMediaPlayer()
                        true
                    }
                    prepareAsync()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                releaseMediaPlayer()
            }
        }

        private fun setupSeekBar() {
            seekRunnable = Runnable {
                mediaPlayer?.let { mp ->
                    if (mp.isPlaying && isMediaPlayerPrepared) {
                        try {
                            val minVal = binding.audioSeekBar.valueFrom
                            val maxVal = binding.audioSeekBar.valueTo
                            val safePos = mp.currentPosition.toFloat().coerceIn(minVal, maxVal)
                            binding.audioSeekBar.value = safePos
                            seekHandler.postDelayed(seekRunnable!!, 100)
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                }
            }
        }

        private fun setupPlaybackControls() {
            binding.playPause.setOnClickListener {
                if (isPlaying) {
                    pauseAudio()
                } else {
                    playAudio()
                }
            }

            binding.preview.setOnClickListener {
                mediaPlayer?.let { mp ->
                    if (isMediaPlayerPrepared) {
                        try {
                            val newPosition = mp.currentPosition - 10000
                            mp.seekTo(maxOf(0, newPosition))
                            val safePos = mp.currentPosition.toFloat().coerceIn(binding.audioSeekBar.valueFrom, binding.audioSeekBar.valueTo)
                            binding.audioSeekBar.value = safePos
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                }
            }

            binding.next.setOnClickListener {
                mediaPlayer?.let { mp ->
                    if (isMediaPlayerPrepared) {
                        try {
                            val newPosition = mp.currentPosition + 10000
                            mp.seekTo(minOf(mp.duration, newPosition))
                            val safePos = mp.currentPosition.toFloat().coerceIn(binding.audioSeekBar.valueFrom, binding.audioSeekBar.valueTo)
                            binding.audioSeekBar.value = safePos
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                }
            }
        }

        private fun playAudio() {
            mediaPlayer?.let { mp ->
                if (isMediaPlayerPrepared) {
                    try {
                        if (currentPlayingPosition != currentPosition) {
                            stopAndResetCurrentAudio()
                        }

                        mp.start()
                        isPlaying = true
                        binding.playPause.setImageResource(R.drawable.pause)
                        seekRunnable?.let { seekHandler.post(it) }

                        currentPlayingPosition = currentPosition
                        currentViewHolder = this@ImageViewHolder
                    } catch (e: Exception) {
                        e.printStackTrace()
                        releaseMediaPlayer()
                    }
                }
            }
        }

        private fun pauseAudio() {
            mediaPlayer?.let { mp ->
                try {
                    if (mp.isPlaying) {
                        mp.pause()
                        isPlaying = false
                        binding.playPause.setImageResource(R.drawable.play)
                        seekRunnable?.let { seekHandler.removeCallbacks(it) }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    releaseMediaPlayer()
                }
            }
        }

        fun stopAndResetAudio() {
            try {
                mediaPlayer?.let { mp ->
                    if (isMediaPlayerPrepared) {
                        if (mp.isPlaying) {
                            mp.pause()
                        }
                        mp.seekTo(0)
                    }
                }
                isPlaying = false
                resetAudioUI()

                if (currentPlayingPosition == currentPosition) {
                    currentPlayingPosition = -1
                    currentViewHolder = null
                }
            } catch (e: Exception) {
                e.printStackTrace()
                releaseMediaPlayer()
            }
        }

        fun releaseMediaPlayer() {
            try {
                mediaPlayer?.let { mp ->
                    if (mp.isPlaying) {
                        mp.stop()
                    }
                    mp.release()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                mediaPlayer = null
                try { audioMediaDataSource?.close() } catch (_: Exception) {}
                audioMediaDataSource = null
                isPlaying = false
                isMediaPlayerPrepared = false
                seekRunnable?.let { seekHandler.removeCallbacks(it) }

                if (currentPlayingPosition == currentPosition) {
                    currentPlayingPosition = -1
                    currentViewHolder = null
                }
            }
        }

        private var lastVideoWidth = 0
        private var lastVideoHeight = 0

        init {
            (binding.videoView.parent as? View)?.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                    if (binding.videoView.visibility == View.VISIBLE && lastVideoWidth > 0 && lastVideoHeight > 0) {
                        fitVideoToContainer(lastVideoWidth, lastVideoHeight)
                    }
                }
            }
        }

        private fun setupCustomVideoControls() {
            ViewCompat.setOnApplyWindowInsetsListener(binding.videoControlsOverlay) { v, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                v.setPadding(systemBars.left, 0, systemBars.right, 0)
                if (systemBars.bottom > 0) {
                    lastSystemBottomInset = systemBars.bottom
                }
                val density = context.resources.displayMetrics.density
                val baseMarginDp = if (isViewOnly) 16 else 96
                val lp = binding.videoBottomControlsCard.layoutParams as? ViewGroup.MarginLayoutParams
                if (lp != null) {
                    lp.bottomMargin = (baseMarginDp * density).toInt() + lastSystemBottomInset
                    binding.videoBottomControlsCard.layoutParams = lp
                }
                insets
            }

            binding.videoBottomControlsCard.setOnClickListener { /* consume */ }

            TelegramAnimations.applyPressBounce(binding.videoCenterPlayPauseCard, 0.90f)
            TelegramAnimations.applyPressBounce(binding.videoRewind10Card, 0.90f)
            TelegramAnimations.applyPressBounce(binding.videoForward10Card, 0.90f)

            val playPauseClick = View.OnClickListener {
                toggleVideoPlayPause()
            }
            binding.videoCenterPlayPauseCard.setOnClickListener(playPauseClick)
            binding.videoPlayPauseBtn.setOnClickListener(playPauseClick)

            binding.videoRewind10Card.setOnClickListener {
                seekVideoBy(-10_000)
            }
            binding.videoForward10Card.setOnClickListener {
                seekVideoBy(10_000)
            }

            binding.videoMuteBtn.setOnClickListener {
                isVideoMuted = !isVideoMuted
                val vol = if (isVideoMuted) 0f else 1f
                try {
                    videoMediaPlayer?.setVolume(vol, vol)
                } catch (_: Exception) {}
                binding.videoMuteBtn.setImageResource(
                    if (isVideoMuted) R.drawable.ic_volume_off else R.drawable.ic_volume_up
                )
            }

            binding.videoSpeedBtn.setOnClickListener {
                val nextIdx = (speedOptions.indexOfFirst { kotlin.math.abs(it - currentVideoSpeed) < 0.01f } + 1) % speedOptions.size
                currentVideoSpeed = speedOptions[nextIdx]
                binding.videoSpeedBtn.text = formatSpeedLabel(currentVideoSpeed)
                applyVideoPlaybackParams()
            }

            binding.videoOrientationBtn.setOnClickListener {
                onFullscreenClick?.invoke()
            }

            binding.videoSeekBar.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) {
                    isUserSeekingVideo = true
                }

                override fun onStopTrackingTouch(slider: Slider) {
                    isUserSeekingVideo = false
                    if (isVideoPrepared) {
                        val pos = slider.value.toInt()
                        binding.videoView.seekTo(pos)
                        binding.videoCurrentTime.text = formatTime(pos)
                    }
                }
            })

            binding.videoSeekBar.addOnChangeListener { _, value, fromUser ->
                if (fromUser) {
                    binding.videoCurrentTime.text = formatTime(value.toInt())
                }
            }
        }

        fun applyControlsVisibility(visible: Boolean, animate: Boolean) {
            if (!isVideoItem) {
                binding.videoControlsOverlay.visibility = View.GONE
                return
            }
            if (visible) {
                if (animate) {
                    binding.videoControlsOverlay.visibility = View.VISIBLE
                    binding.videoControlsOverlay.animate()
                        .alpha(1f)
                        .setDuration(240L)
                        .setInterpolator(TelegramAnimations.EASE_OUT_QUINT)
                        .setListener(null)
                        .start()
                } else {
                    binding.videoControlsOverlay.animate().cancel()
                    binding.videoControlsOverlay.visibility = View.VISIBLE
                    binding.videoControlsOverlay.alpha = 1f
                }
            } else {
                if (animate) {
                    binding.videoControlsOverlay.animate()
                        .alpha(0f)
                        .setDuration(200L)
                        .setInterpolator(TelegramAnimations.EASE_OUT_QUINT)
                        .withEndAction {
                            if (!areControlsVisible || !isVideoItem) {
                                binding.videoControlsOverlay.visibility = View.GONE
                            }
                        }
                        .start()
                } else {
                    binding.videoControlsOverlay.animate().cancel()
                    binding.videoControlsOverlay.alpha = 0f
                    binding.videoControlsOverlay.visibility = View.GONE
                }
            }
        }

        private fun toggleVideoPlayPause() {
            if (!isVideoPrepared) return
            if (binding.videoView.isPlaying) {
                isVideoPlayingRequested = false
                binding.videoView.pause()
                stopVideoProgressUpdater()
                updateVideoPlayPauseIcons(playing = false)
            } else {
                isVideoPlayingRequested = true
                binding.videoView.start()
                applyVideoPlaybackParams()
                startVideoProgressUpdater()
                updateVideoPlayPauseIcons(playing = true)
            }
        }

        fun startVideoIfPreparedAndActive() {
            if (isVideoItem && isVideoPrepared && !binding.videoView.isPlaying) {
                isVideoPlayingRequested = true
                binding.videoView.start()
                applyVideoPlaybackParams()
                startVideoProgressUpdater()
                updateVideoPlayPauseIcons(playing = true)
            }
        }

        fun pauseVideo() {
            isVideoPlayingRequested = false
            if (isVideoItem && isVideoPrepared && binding.videoView.isPlaying) {
                binding.videoView.pause()
                stopVideoProgressUpdater()
                updateVideoPlayPauseIcons(playing = false)
            }
        }

        private fun seekVideoBy(deltaMs: Int) {
            if (!isVideoPrepared) return
            val duration = binding.videoView.duration.coerceAtLeast(0)
            val target = (binding.videoView.currentPosition + deltaMs).coerceIn(0, duration)
            binding.videoView.seekTo(target)
            binding.videoSeekBar.value = target.toFloat().coerceIn(binding.videoSeekBar.valueFrom, binding.videoSeekBar.valueTo)
            binding.videoCurrentTime.text = formatTime(target)
        }

        private fun applyVideoPlaybackParams() {
            val mp = videoMediaPlayer ?: return
            if (!isVideoPrepared || !binding.videoView.isPlaying) return
            try {
                mp.playbackParams = mp.playbackParams.setSpeed(currentVideoSpeed)
            } catch (e: Exception) {
                Log.w("ImagePreviewAdapter", "Failed to apply playback speed", e)
            }
        }

        private fun updateVideoPlayPauseIcons(playing: Boolean) {
            val iconRes = if (playing) R.drawable.pause else R.drawable.play
            binding.videoCenterPlayPause.setImageResource(iconRes)
            binding.videoPlayPauseBtn.setImageResource(iconRes)
        }

        private fun startVideoProgressUpdater() {
            stopVideoProgressUpdater()
            val runnable = object : Runnable {
                override fun run() {
                    if (isVideoItem && isVideoPrepared && !isUserSeekingVideo) {
                        try {
                            val current = binding.videoView.currentPosition.coerceAtLeast(0)
                            val maxVal = binding.videoSeekBar.valueTo
                            val minVal = binding.videoSeekBar.valueFrom
                            binding.videoSeekBar.value = current.toFloat().coerceIn(minVal, maxVal)
                            binding.videoCurrentTime.text = formatTime(current)
                        } catch (_: Exception) {}
                    }
                    if (isVideoItem && isVideoPrepared && isVideoPlayingRequested) {
                        videoProgressHandler.postDelayed(this, 250L)
                    }
                }
            }
            videoProgressRunnable = runnable
            videoProgressHandler.post(runnable)
        }

        private fun stopVideoProgressUpdater() {
            videoProgressRunnable?.let { videoProgressHandler.removeCallbacks(it) }
            videoProgressRunnable = null
        }

        fun releaseVideoPlayer() {
            stopVideoProgressUpdater()
            isVideoPrepared = false
            isVideoItem = false
            isVideoPlayingRequested = false
            lastVideoWidth = 0
            lastVideoHeight = 0
            videoMediaPlayer = null
            try {
                binding.videoView.stopPlayback()
            } catch (_: Exception) {}
            binding.videoLoadingIndicator.visibility = View.GONE
            binding.videoCenterControls.visibility = View.VISIBLE
            binding.videoControlsOverlay.visibility = View.GONE
        }

        fun cancelPendingBind() {
            bindJob?.cancel()
            bindJob = null
        }

        private fun formatSpeedLabel(speed: Float): String {
            return if (speed == speed.toInt().toFloat()) {
                "${speed.toInt()}x"
            } else {
                "${speed}x"
            }
        }

        private fun formatTime(ms: Int): String {
            val totalSeconds = (ms / 1000).coerceAtLeast(0)
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val seconds = totalSeconds % 60
            return if (hours > 0) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }

        private fun fitVideoToContainer(videoWidth: Int, videoHeight: Int) {
            if (videoWidth <= 0 || videoHeight <= 0) return
            lastVideoWidth = videoWidth
            lastVideoHeight = videoHeight
            val container = binding.videoView.parent as? View ?: return
            container.post {
                val cw = container.width
                val ch = container.height
                if (cw <= 0 || ch <= 0) return@post
                val scale = minOf(cw.toFloat() / videoWidth, ch.toFloat() / videoHeight)
                val targetW = (videoWidth * scale).toInt().coerceAtLeast(1)
                val targetH = (videoHeight * scale).toInt().coerceAtLeast(1)
                val lp = binding.videoView.layoutParams
                if (lp.width != targetW || lp.height != targetH) {
                    lp.width = targetW
                    lp.height = targetH
                    binding.videoView.layoutParams = lp
                }
            }
        }

        private fun playVideoAtPosition(position: Int) {
            if (position < images.size) {
                val nextFile = images[position]
                val fileType = FileManager.getFileType(images[position])
                if (fileType == FileManager.FileType.VIDEO) {
                    val videoUri = Uri.fromFile(nextFile)
                    binding.videoView.setVideoURI(videoUri)
                    binding.videoView.start()
                }
            }
        }
    }

    override fun onViewAttachedToWindow(holder: ImageViewHolder) {
        super.onViewAttachedToWindow(holder)
        attachedHolders.add(holder)
        holder.applyControlsVisibility(areControlsVisible, animate = false)
    }

    override fun onViewDetachedFromWindow(holder: ImageViewHolder) {
        super.onViewDetachedFromWindow(holder)
        attachedHolders.remove(holder)
        holder.pauseVideo()
    }

    override fun onViewRecycled(holder: ImageViewHolder) {
        super.onViewRecycled(holder)
        attachedHolders.remove(holder)
        holder.cancelPendingBind()
        holder.releaseMediaPlayer()
        holder.releaseVideoPlayer()
        holder.cleanupTempFile()
        try { Glide.with(context).clear(holder.itemView.findViewById<android.view.View>(R.id.imageView)) } catch (_: Exception) {}
    }

    fun setControlsVisible(visible: Boolean, animate: Boolean) {
        areControlsVisible = visible
        attachedHolders.forEach { it.applyControlsVisibility(visible, animate) }
    }

    fun onPageSelected(position: Int) {
        activePosition = position
        attachedHolders.forEach { holder ->
            if (holder.bindingAdapterPosition == position) {
                holder.startVideoIfPreparedAndActive()
            } else {
                holder.pauseVideo()
            }
        }
    }

    fun onItemScrolledAway(position: Int) {
        if (currentPlayingPosition == position) {
            stopAndResetCurrentAudio()
        }
        attachedHolders.filter { it.bindingAdapterPosition == position }.forEach {
            it.pauseVideo()
        }
    }

    fun releaseAllResources(destroy: Boolean = false) {
        stopAndResetCurrentAudio()
        if (destroy) {
            allHolders.toList().forEach { holder ->
                holder.cancelPendingBind()
                holder.releaseMediaPlayer()
                holder.releaseVideoPlayer()
                holder.cleanupTempFile()
            }
            allHolders.clear()
            attachedHolders.clear()
        } else {
            attachedHolders.forEach { it.pauseVideo() }
        }
    }
}
