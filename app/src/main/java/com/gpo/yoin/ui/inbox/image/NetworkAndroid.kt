package com.gpo.yoin.ui.inbox.image

import android.content.Context
import android.net.ConnectivityManager

/** Whether the device has a network at all: without one the page says so in place of 未找到. */
internal fun Context.hasNetwork(): Boolean = getSystemService(ConnectivityManager::class.java)?.activeNetwork != null
