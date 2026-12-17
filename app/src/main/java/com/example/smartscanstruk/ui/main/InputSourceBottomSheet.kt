package com.example.smartscanstruk.ui.main

import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.os.BundleCompat
import com.example.smartscanstruk.R
import com.example.smartscanstruk.databinding.BottomSheetInputSourceBinding
import com.example.smartscanstruk.ui.scan.ScanActivity
import com.example.smartscanstruk.ui.validasi.ValidasiActivity
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import java.io.File

/**
 * Layar 2: BottomSheet 'Tambah struk' untuk memilih sumber input (galeri, kamera, atau manual).
 */
class InputSourceBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetInputSourceBinding? = null
    private val binding get() = _binding!!

    private var pendingCameraUri: Uri? = null
    private var pendingCameraFilePath: String? = null

    private val pickMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { selectedUri ->
        Log.d(LOG_TAG, "galleryResult: uri=$selectedUri")
        if (selectedUri != null && isAdded) {
            navigateToScan(selectedUri)
        }
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { isSuccess ->
        val capturedUri = pendingCameraUri
        Log.d(LOG_TAG, "cameraResult: success=$isSuccess, uri=$capturedUri")
        if (isSuccess && capturedUri != null && isAdded) {
            pendingCameraUri = null
            pendingCameraFilePath = null
            navigateToScan(capturedUri)
        } else {
            cleanupPendingCameraFile()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            pendingCameraUri = BundleCompat.getParcelable(
                savedInstanceState,
                STATE_CAMERA_URI,
                Uri::class.java
            )
            pendingCameraFilePath = savedInstanceState.getString(STATE_CAMERA_FILE_PATH)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetInputSourceBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.cardOptionGallery.setOnClickListener {
            Log.d(LOG_TAG, "sourceSelected: galeri")
            pickMediaLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }

        binding.cardOptionCamera.setOnClickListener {
            Log.d(LOG_TAG, "sourceSelected: kamera")
            launchCameraCapture()
        }

        binding.cardOptionManual.setOnClickListener {
            Log.d(LOG_TAG, "sourceSelected: isi_manual -> ValidasiActivity")
            val context = requireContext()
            dismissAllowingStateLoss()
            startActivity(ValidasiActivity.createManualIntent(context))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putParcelable(STATE_CAMERA_URI, pendingCameraUri)
        outState.putString(STATE_CAMERA_FILE_PATH, pendingCameraFilePath)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun launchCameraCapture() {
        val context = requireContext()
        val uri = runCatching {
            val captureDir = File(context.cacheDir, CAMERA_CAPTURE_DIR).apply { mkdirs() }
            val imageFile = File.createTempFile("struk_", ".jpg", captureDir)
            pendingCameraFilePath = imageFile.absolutePath
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                imageFile
            )
        }.getOrElse {
            Toast.makeText(context, R.string.error_camera_file, Toast.LENGTH_SHORT).show()
            return
        }

        pendingCameraUri = uri
        try {
            takePictureLauncher.launch(uri)
        } catch (_: ActivityNotFoundException) {
            cleanupPendingCameraFile()
            Toast.makeText(context, R.string.error_camera_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun navigateToScan(imageUri: Uri) {
        val context = requireContext()
        dismissAllowingStateLoss()
        startActivity(ScanActivity.createIntent(context, imageUri))
    }

    private fun cleanupPendingCameraFile() {
        pendingCameraFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        pendingCameraUri = null
        pendingCameraFilePath = null
    }

    companion object {
        const val TAG = "InputSourceBottomSheet"
        private const val LOG_TAG = "SmartScan_Main"
        private const val CAMERA_CAPTURE_DIR = "camera_captures"
        private const val STATE_CAMERA_URI = "state_camera_uri"
        private const val STATE_CAMERA_FILE_PATH = "state_camera_file_path"

        fun newInstance(): InputSourceBottomSheet = InputSourceBottomSheet()
    }
}
