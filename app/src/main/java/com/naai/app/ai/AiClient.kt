package com.naai.app.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

data class ApiMsg(val role: String, val text: String)

class AiException(val kind: Kind, val detail: String = "") : Exception(detail) {
    enum class Kind { NOMODEL, NOVISION, LOAD, GEN, UNKNOWN }
}

object Net {
    fun isOnline(c: Context): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return false
        val n = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(n) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
