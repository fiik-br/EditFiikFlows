package com.fiik.EditFlows

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry

/** Em Android 9 e anteriores a galeria exige WRITE_EXTERNAL_STORAGE em runtime. */
fun grantLegacyStoragePermission() {
    if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val packageName = context.packageName
        val permissions = listOf(
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
        for (permission in permissions) {
            val command = "pm grant $packageName $permission"
            val descriptor = instrumentation.uiAutomation.executeShellCommand(command)
            val output = ParcelFileDescriptor.AutoCloseInputStream(descriptor)
                .use { it.readBytes().toString(Charsets.UTF_8) }
            if (output.isNotBlank()) Log.w("TestPermissions", "pm grant $permission: $output")
        }
        val granted = permissions.all {
            context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
        if (!granted) {
            throw AssertionError("Permissões de armazenamento não concedidas: $packageName")
        }
    }
}
