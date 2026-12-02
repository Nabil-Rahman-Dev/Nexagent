package com.nabil.nexagnet.automation

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/** Invisible activity that shows the Android runtime-permission dialog and closes itself. */
class PermissionRequestActivity : ComponentActivity() {

    private val launcher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val perms = intent.getStringArrayExtra(EXTRA_PERMISSIONS)?.toList().orEmpty()
        if (perms.isEmpty()) {
            finish()
            return
        }
        launcher.launch(perms.toTypedArray())
    }

    companion object {
        const val EXTRA_PERMISSIONS = "permissions"
    }
}
