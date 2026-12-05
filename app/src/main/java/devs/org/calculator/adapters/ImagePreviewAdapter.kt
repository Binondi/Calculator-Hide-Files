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
import android.widget.MediaController
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.AsyncListDiffer
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import devs.org.calculator.R
import devs.org.calculator.database.AppDatabase
import devs.org.calculator.database.HiddenFileRepository
import devs.org.calculator.databinding.ViewpagerItemsBinding
import devs.org.calculator.utils.FileManager
import devs.org.calculator.utils.SecurityUtils.getDecryptedPreviewFile
import devs.org.calculator.utils.SecurityUtils.getUriForPreviewFile
import kotlinx.coroutines.launch
import java.io.File

class ImagePreviewAdapter(
    private val context: Context,
    private var lifecycleOwner: LifecycleOwner,
    private val onToggleControls: () -> Unit,
    private val onFullscreenClick: (() -> Unit)? = null
) : RecyclerView.Adapter<ImagePreviewAdapter.ImageViewHolder>() {

    private val differ = AsyncListDiffer(this, FileDiffCallback())
    private var currentPlayingPosition = -1
    private var currentViewHolder: ImageViewHolder? = null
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
        return ImageViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ImageViewHolder, position: Int) {
        val imageUrl = images[position]
        val fileType = FileManager(context,lifecycleOwner).getFileType(imageUrl)
        stopAndResetCurrentAudio()

        holder.bind(imageUrl, position,fileType)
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
        private var isMediaPlayerPrepared = false
        private var isPlaying = false
        private var currentPosition = 0
        private var tempDecryptedFile: File? = null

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
        }

        fun bind(file: File, position: Int, decryptedFileType: FileManager.FileType) {
            currentPosition = position

            releaseMediaPlayer()
            resetAudioUI()
            cleanupTempFile()
            
            try {
                lifecycleOwner.lifecycleScope.launch {
                    val hiddenFile = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        hiddenFileRepository.getHiddenFileByPath(file.absolutePath)
                    }
                    val isEncrypted = hiddenFile?.isEncrypted ?: file.name.endsWith(FileManager.ENCRYPTED_EXTENSION)
                    if (isEncrypted) {
                        val (resolvedType, decrypted) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            if (hiddenFile != null) {
                                hiddenFile.fileType to getDecryptedPreviewFile(context, hiddenFile)
                            } else {
                                val headerMeta = devs.org.calculator.utils.SecurityUtils.readMetadataFromEncryptedFile(context, file)
                                val ext = headerMeta?.originalExtension?.takeIf { extStr -> extStr.isNotBlank() } ?: ".tmp"
                                val cacheFile = File(context.cacheDir, "preview_${System.currentTimeMillis()}$ext")
                                val ok = devs.org.calculator.utils.SecurityUtils.decryptFile(context, file, cacheFile)
                                val type = headerMeta?.fileType ?: decryptedFileType
                                type to (if (ok && cacheFile.exists() && cacheFile.length() > 0) cacheFile else null)
                            }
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
                        displayFile(file, decryptedFileType, false)
                    }
                }
            } catch (e: Exception) {
                Log.e("ImagePreviewAdapter", context.getString(R.string.error_in_bind, e.message))
                displayFile(file, decryptedFileType, false)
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
                        binding.imageView.visibility = View.GONE
                        binding.audioBg.visibility = View.GONE
                        binding.videoView.visibility = View.VISIBLE
                        binding.btnFullscreen.visibility = View.VISIBLE

                        binding.videoView.setOnPreparedListener { mp ->
                            fitVideoToContainer(mp.videoWidth, mp.videoHeight)
                        }
                        binding.videoView.setVideoURI(uri)
                        binding.videoView.start()

                        val mediaController = MediaController(context)
                        mediaController.setAnchorView(binding.videoView)
                        binding.videoView.setMediaController(mediaController)

                        binding.btnFullscreen.setOnClickListener {
                            onFullscreenClick?.invoke()
                        }

                        mediaController.setPrevNextListeners(
                            {
                                val nextPosition = (adapterPosition + 1) % images.size
                                playVideoAtPosition(nextPosition)
                            },
                            {
                                val prevPosition = if (adapterPosition - 1 < 0) images.size - 1 else adapterPosition - 1
                                playVideoAtPosition(prevPosition)
                            }
                        )

                        binding.videoView.setOnCompletionListener {
                            val nextPosition = (adapterPosition + 1) % images.size
                            playVideoAtPosition(nextPosition)
                        }
                    }
                    FileManager.FileType.IMAGE -> {
                        binding.imageView.visibility = View.VISIBLE
                        binding.videoView.visibility = View.GONE
                        binding.audioBg.visibility = View.GONE
                        binding.btnFullscreen.visibility = View.GONE
                        Glide.with(context)
                            .load(uri)
                            .error(R.drawable.ic_file)
                            .into(binding.imageView)
                    }
                    FileManager.FileType.AUDIO -> {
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
                        binding.audioTitle.text = file.name

                        setupAudioPlayer(audioFile)
                        setupPlaybackControls()
                    }
                    else -> {
                        binding.imageView.visibility = View.VISIBLE
                        binding.audioBg.visibility = View.GONE
                        binding.videoView.visibility = View.GONE
                        binding.btnFullscreen.visibility = View.GONE
                        Glide.with(context)
                            .load(uri)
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

        fun getFileFromUri(context: Context, uri: Uri): File? {
            return try {
                val inputStream = context.contentResolver.openInputStream(uri)
                val tempFile = File.createTempFile("temp_audio", null, context.cacheDir)
                tempFile.outputStream().use { output ->
                    inputStream?.copyTo(output)
                }
                tempFile
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }

        private fun showEncryptedError() {
            binding.imageView.visibility = View.VISIBLE
            binding.videoView.visibility = View.GONE
            binding.audioBg.visibility = View.GONE
            binding.btnFullscreen.visibility = View.GONE
            binding.imageView.setImageResource(R.drawable.encrypted)
        }

        private fun cleanupTempFile() {
            tempDecryptedFile = null
        }

        private fun resetAudioUI() {
            binding.playPause.setImageResource(R.drawable.play)
            binding.audioSeekBar.value = 0f
            binding.audioSeekBar.valueTo = 100f
            seekRunnable?.let { seekHandler.removeCallbacks(it) }
        }

        private fun setupAudioPlayer(file: File) {
            try {
                mediaPlayer = MediaPlayer().apply {
                    setDataSource(file.absolutePath)
                    setOnPreparedListener { mp ->
                        binding.audioSeekBar.valueTo = mp.duration.toFloat()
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
            binding.audioSeekBar.addOnChangeListener { _, value, fromUser ->
                if (fromUser && mediaPlayer != null && isMediaPlayerPrepared) {
                    mediaPlayer?.seekTo(value.toInt())
                }
            }

            seekRunnable = Runnable {
                mediaPlayer?.let { mp ->
                    if (mp.isPlaying && isMediaPlayerPrepared) {
                        try {
                            binding.audioSeekBar.value = mp.currentPosition.toFloat()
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
                            binding.audioSeekBar.value = mp.currentPosition.toFloat()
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
                            binding.audioSeekBar.value = mp.currentPosition.toFloat()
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
                    if (mp.isPlaying) {
                        mp.stop()
                        mp.prepare()
                    } else if (isMediaPlayerPrepared) {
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
            if (position in images.indices) {
                val nextFile = images[position]
                if (nextFile.name.endsWith(FileManager.ENCRYPTED_EXTENSION)) {
                    lifecycleOwner.lifecycleScope.launch {
                        val decrypted = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            val hiddenFile = hiddenFileRepository.getHiddenFileByPath(nextFile.absolutePath)
                            if (hiddenFile != null && hiddenFile.fileType == FileManager.FileType.VIDEO) {
                                getDecryptedPreviewFile(context, hiddenFile)
                            } else {
                                val meta = devs.org.calculator.utils.SecurityUtils.readMetadataFromEncryptedFile(context, nextFile)
                                if (meta?.fileType == FileManager.FileType.VIDEO) {
                                    val cacheFile = File(context.cacheDir, "preview_${System.currentTimeMillis()}${meta.originalExtension}")
                                    if (devs.org.calculator.utils.SecurityUtils.decryptFile(context, nextFile, cacheFile)) cacheFile else null
                                } else null
                            }
                        }
                        if (decrypted != null && decrypted.exists()) {
                            tempDecryptedFile = decrypted
                            binding.videoView.setVideoURI(Uri.fromFile(decrypted))
                            binding.videoView.start()
                        }
                    }
                } else {
                    val fileType = FileManager(context, lifecycleOwner).getFileType(nextFile)
                    if (fileType == FileManager.FileType.VIDEO) {
                        val videoUri = Uri.fromFile(nextFile)
                        binding.videoView.setVideoURI(videoUri)
                        binding.videoView.start()
                    }
                }
            }
        }
    }

    override fun onViewRecycled(holder: ImageViewHolder) {
        super.onViewRecycled(holder)
        holder.releaseMediaPlayer()
    }

    fun onItemScrolledAway(position: Int) {
        if (currentPlayingPosition == position) {
            stopAndResetCurrentAudio()
        }
    }

    fun releaseAllResources() {
        stopAndResetCurrentAudio()
    }
}
