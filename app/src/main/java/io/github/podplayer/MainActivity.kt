package io.github.podplayer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val vm: PodViewModel by viewModels()

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { vm.loadLibrary() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PodApp(vm) }

        val need = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            need += Manifest.permission.READ_MEDIA_AUDIO
            need += Manifest.permission.POST_NOTIFICATIONS
        } else {
            need += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val missing = need.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) vm.loadLibrary() else permissions.launch(missing.toTypedArray())
    }
}
