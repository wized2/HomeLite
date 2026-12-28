package com.endroid.home

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat

object IconPack {

    fun loadIcon(context: Context, pm: PackageManager, info: ResolveInfo, label: String): Drawable {
        val pkg = info.activityInfo.packageName.lowercase()
        val lowerLabel = label.trim().lowercase()
        val resId = resolveCustomIconRes(pkg, lowerLabel)
        if (resId != 0) {
            ContextCompat.getDrawable(context, resId)?.let { return it }
        }
        return info.loadIcon(pm)
    }

    private fun resolveCustomIconRes(pkg: String, label: String): Int {
        return when {
            pkg.contains("dialer") ||
                pkg.contains("telecom") ||
                pkg.endsWith(".phone") ||
                pkg == "com.android.phone" ||
                pkg == "com.samsung.android.incallui" ||
                label == "phone" -> R.drawable.ic_phone

            pkg.contains("mms") ||
                pkg.contains("messaging") ||
                pkg.contains("messages") ||
                pkg.contains("sms") ||
                label == "messages" ||
                label == "messaging" -> R.drawable.ic_messages

            pkg.contains("contacts") ||
                pkg.contains("addressbook") ||
                label == "contacts" -> R.drawable.ic_contacts

            pkg.contains("camera") ||
                pkg.contains("snapcam") ||
                pkg.contains("gcam") ||
                label == "camera" -> R.drawable.ic_camera

            pkg.contains("gallery") ||
                pkg.contains("photos") ||
                pkg.contains("mediapicker") ||
                label == "gallery" ||
                label == "photos" -> R.drawable.ic_gallery

            pkg.contains("calendar") ||
                label == "calendar" -> R.drawable.ic_calendar

            pkg.contains("deskclock") ||
                pkg.endsWith(".clock") ||
                pkg.contains(".alarmclock") ||
                label == "clock" -> R.drawable.ic_clock

            pkg.contains("calculator") ||
                pkg.endsWith(".calc") ||
                label == "calculator" -> R.drawable.ic_calculator

            pkg == "com.android.stk" ||
                pkg == "com.android.stk2" ||
                pkg.endsWith(".stk") ||
                pkg.contains("simtoolkit") ||
                label == "sim toolkit" ||
                label == "stk" ||
                label == "sim menu" -> R.drawable.ic_sim_toolkit

            pkg.contains("fmradio") ||
                pkg.endsWith(".radio") ||
                label == "radio" ||
                label == "fm radio" -> R.drawable.ic_radio

            pkg.contains("filemanager") ||
                pkg.contains("filesjump") ||
                pkg.contains("documentsui") ||
                pkg.contains("myfiles") ||
                pkg.endsWith(".files") ||
                pkg == "com.google.android.apps.nbu.files" ||
                label == "files" ||
                label == "file manager" ||
                label == "my files" ||
                label == "filesjump" -> R.drawable.ic_files

            pkg == "com.android.settings" ||
                pkg.endsWith(".settings") ||
                label == "settings" -> R.drawable.ic_settings

            pkg == "com.android.chrome" ||
                pkg == "org.mozilla.firefox" ||
                pkg == "org.mozilla.focus" ||
                pkg == "com.brave.browser" ||
                pkg == "com.microsoft.emmx" ||
                pkg == "com.opera.browser" ||
                pkg == "com.opera.mini.native" ||
                pkg == "com.sec.android.app.sbrowser" ||
                pkg == "com.duckduckgo.mobile.android" ||
                pkg.contains("browser") ||
                label == "browser" ||
                label == "chrome" -> R.drawable.ic_browser

            else -> 0
        }
    }
}
