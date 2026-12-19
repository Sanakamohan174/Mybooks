package com.bookshelf.videoplayer

import android.Manifest
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.bookshelf.videoplayer.player.QueueItem
import com.bookshelf.videoplayer.ui.MainViewModel
import com.bookshelf.videoplayer.ui.MainUi
import com.bookshelf.videoplayer.ui.theme.CineTheme

class MainActivity : FragmentActivity() {

    private val vm: MainViewModel by viewModels()
    private val handler = Handler(Looper.getMainLooper())
    private val reload = Runnable { vm.load() }

    // New or removed videos (camera, downloads): refresh the list, at most every couple of seconds.
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            handler.removeCallbacks(reload)
            handler.postDelayed(reload, 1500)
        }
    }

    val videoPermission: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_VIDEO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun refreshPermission() {
        val granted = ContextCompat.checkSelfPermission(this, videoPermission) == PackageManager.PERMISSION_GRANTED
        val changed = granted != vm.hasPermission
        vm.hasPermission = granted
        if (granted && (changed || !vm.loadedOnce)) vm.load()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        refreshPermission()
        contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        setContent {
            CineTheme {
                MainUi(this, vm)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        refreshPermission()
    }

    override fun onStop() {
        super.onStop()
        // Lock the private folder whenever you leave, except to watch one of its videos.
        if (vm.keepVaultOpenOnce) vm.keepVaultOpenOnce = false else vm.vaultUnlocked = false
    }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(observer)
        super.onDestroy()
    }

    fun play(items: List<QueueItem>, index: Int, private: Boolean = false) {
        if (private) vm.keepVaultOpenOnce = true
        PlayerActivity.launch(this, items, index)
    }

    val canUseFingerprint: Boolean
        get() = BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS

    fun askFingerprint(onSuccess: () -> Unit) {
        if (!canUseFingerprint) return
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Open private folder")
                .setSubtitle("Use your fingerprint or face")
                .setNegativeButtonText("Use PIN")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                .build()
        )
    }
}
