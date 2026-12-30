package io.github.senposage.wireguardtether.companion

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import io.github.senposage.wireguardtether.wireguard.LocalDeviceName
import io.github.senposage.wireguardtether.wireguard.PairingProtocol
import io.github.senposage.wireguardtether.wireguard.showReleaseDiagnostics
import io.github.senposage.wireguardtether.wireguard.R as WireGuardResources
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class CompanionActivity : ComponentActivity() {
  @Inject internal lateinit var store: PairingStore
  @Inject internal lateinit var wifi: WifiHosts
  @Inject internal lateinit var dispatchers: CompanionDispatchers

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    (application as CompanionApp).component.inject(this)
    setContent {
      MaterialTheme(
          colorScheme =
              darkColorScheme(
                  primary = Color(0xFF68E2B5),
                  onPrimary = Color(0xFF003829),
                  background = Color(0xFF111C1C),
                  onBackground = Color(0xFFDCE6E4),
                  surface = Color(0xFF111C1C),
                  onSurface = Color(0xFFDCE6E4),
                  onSurfaceVariant = Color(0xFFBECBC9),
                  outline = Color(0xFF899895),
                  tertiaryContainer = Color(0xFF573F0D),
                  onTertiaryContainer = Color(0xFFFFDB96),
              ),
      ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          Setup()
        }
      }
    }
  }

  override fun onResume() {
    super.onResume()
    lifecycleScope.launch(context = dispatchers.main) {
      val paired =
          try {
            store.load() != null
          } catch (_: IOException) {
            false
          }
      if (
          paired &&
              lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
              hasLocalNetworkPermission() &&
              VpnService.prepare(this@CompanionActivity) == null
      ) {
        CompanionVpnService.start(this@CompanionActivity)
      }
    }
  }

  private fun hasLocalNetworkPermission(): Boolean =
      Build.VERSION.SDK_INT < 37 ||
          checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) ==
              PackageManager.PERMISSION_GRANTED

  @Composable
  private fun Setup() {
    val scope = rememberCoroutineScope()
    val status by CompanionVpnService.status.collectAsState()
    val pairedPhone by store.phoneDetails.collectAsState(initial = PairingStore.PhoneDetails())
    val paired by store.paired.collectAsState(initial = null)
    val deviceName = remember { LocalDeviceName.read(this) }
    var code by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val vpnApproval =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
          if (it.resultCode == RESULT_OK) CompanionVpnService.start(this)
          else message = "Approve the Android VPN request to connect."
        }
    fun enableVpn() {
      val approval = VpnService.prepare(this)
      if (approval == null) CompanionVpnService.start(this) else vpnApproval.launch(approval)
    }
    fun configure() {
      if (paired == true) {
        enableVpn()
        return
      }
      busy = true
      message = null
      val submittedCode = code
      val submittedAddress = address
      scope.launch {
        try {
          withContext(dispatchers.io) {
            val keys = store.loadOrCreateKeys()
            val enrollment = wifi.pair(keys, submittedCode, submittedAddress)
            store.savePairing(enrollment)
          }
          code = ""
          enableVpn()
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          message = e.message ?: "Pairing failed. Check this device’s Wi-Fi and try again."
        } finally {
          busy = false
        }
      }
    }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
          if (granted) configure()
          else message = "Allow local network access to connect to the phone."
        }
    val activate = {
      if (hasLocalNetworkPermission()) configure()
      else permission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      Column(
          modifier =
              Modifier.widthIn(max = 580.dp)
                  .fillMaxWidth()
                  .verticalScroll(rememberScrollState())
                  .padding(28.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
          Surface(
              modifier = Modifier.size(44.dp),
              color = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
              shape = MaterialTheme.shapes.medium,
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                  painter = painterResource(R.drawable.ic_tether),
                  contentDescription = null,
                  modifier = Modifier.size(24.dp),
              )
            }
          }
          Text(getString(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        }
        if (paired == true) {
          deviceName?.let { Text(getString(R.string.this_device_name, it)) }
          pairedPhone.name?.let { Text(getString(R.string.paired_phone_name, it)) }
          pairedPhone.address?.let { Text(getString(R.string.paired_phone_address, it)) }
          Text(
              status.message,
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.primary,
          )
          val alwaysOn = status.alwaysOn
          if (alwaysOn == true) {
            Text(getString(R.string.always_on_enabled))
          } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = MaterialTheme.shapes.medium,
            ) {
              Column(
                  modifier = Modifier.padding(14.dp),
                  verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Text(
                    getString(
                        if (alwaysOn == false) R.string.always_on_off
                        else R.string.always_on_check,
                    ),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(getString(R.string.always_on_warning))
              }
            }
          }
          Button(onClick = activate) { Text("Connect now") }
          OutlinedButton(
              onClick = {
                try {
                  startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                } catch (_: android.content.ActivityNotFoundException) {
                  startActivity(Intent(Settings.ACTION_SETTINGS))
                }
              },
          ) {
            Text("Open Android VPN settings")
          }
          TextButton(
              enabled = !busy,
              onClick = {
                busy = true
                scope.launch {
                  try {
                    store.forget()
                    stopService(Intent(this@CompanionActivity, CompanionVpnService::class.java))
                    message = null
                  } catch (e: CancellationException) {
                    throw e
                  } catch (e: Exception) {
                    message = e.message
                  } finally {
                    busy = false
                  }
                }
              },
          ) {
            Text("Forget phone")
          }
        } else if (paired == false) {
          Text(
              "Join the phone’s sharing Wi-Fi with the Wi-Fi proxy set to None. On the phone, open WireGuard tethering and select Pair device.",
          )
          OutlinedTextField(
              value = code,
              onValueChange = {
                code = it.filter { digit -> digit in '0'..'9' }.take(PairingProtocol.PIN_LENGTH)
              },
              modifier = Modifier.fillMaxWidth(),
              singleLine = true,
              enabled = !busy,
              label = { Text("8-digit pairing PIN") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
              textStyle =
                  MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
          )
          OutlinedTextField(
              value = address,
              onValueChange = { address = it },
              modifier = Modifier.fillMaxWidth(),
              singleLine = true,
              enabled = !busy,
              label = { Text(getString(R.string.pairing_address_optional)) },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
          )
          Button(enabled = !busy && PairingProtocol.isPin(code), onClick = activate) {
            Text(if (busy) "Pairing…" else "Pair and connect")
          }
        }
        OutlinedButton(
            onClick = {
              val report = CompanionVpnService.diagnostics(BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT, paired)
              showReleaseDiagnostics(this@CompanionActivity, report.render())
            },
        ) {
          Text(getString(WireGuardResources.string.release_diagnostics))
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
      }
    }
  }
}
