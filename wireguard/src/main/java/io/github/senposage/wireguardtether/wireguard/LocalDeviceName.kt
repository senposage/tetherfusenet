package io.github.senposage.wireguardtether.wireguard

import android.content.Context
import android.os.Build
import android.provider.Settings

object LocalDeviceName {
  fun read(context: Context): String? {
    val configured =
        try {
          Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        } catch (_: SecurityException) {
          null
        }
    return configured?.trim()?.takeIf(String::isNotEmpty)
        ?: Build.MODEL.trim().takeIf(String::isNotEmpty)
  }
}
