package com.diegoluan.stackfactory

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat

/** Identity of the installed APK, not a string copied from the source version. */
internal data class InstalledAppVersion(val name: String, val code: Long, val debug: Boolean) {
    val label: String get() = "v$name • build $code\n${if (debug) "DEBUG" else "RELEASE"}"

    companion object {
        @Suppress("DEPRECATION")
        fun read(context: Context): InstalledAppVersion? = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val name = requireNotNull(info.versionName)
            InstalledAppVersion(name, PackageInfoCompat.getLongVersionCode(info),
                context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        }.getOrNull()
    }
}

@Composable
internal fun AppVersionLabel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val text = remember(context) { InstalledAppVersion.read(context)?.label ?: "Versão indisponível" }
    val shape = RoundedCornerShape(10.dp)
    Text(
        text = text,
        color = Color(0xFFE2F0FF),
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        modifier = modifier.testTag("sf_app_version")
            .background(Color(0xE512203B), shape)
            .border(1.dp, Color(0xFF52718D), shape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}
