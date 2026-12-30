package io.github.senposage.wireguardtether.wireguard

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

fun showReleaseDiagnostics(context: Context, report: String) {
  AlertDialog.Builder(context)
      .setTitle(R.string.release_diagnostics)
      .setMessage(report)
      .setNegativeButton(android.R.string.cancel, null)
      .setPositiveButton(R.string.copy_release_diagnostics) { _, _ ->
        val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
        clipboard.setPrimaryClip(
            ClipData.newPlainText(context.getString(R.string.release_diagnostics), report),
        )
      }
      .show()
}
