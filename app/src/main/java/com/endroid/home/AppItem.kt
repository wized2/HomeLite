package com.endroid.home

import android.graphics.drawable.Drawable

data class AppItem(
    val componentKey: String,
    val packageName: String,
    val className: String,
    val label: String,
    val icon: Drawable,
    val isSystemApp: Boolean
)
