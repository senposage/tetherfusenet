/*
 * Copyright 2026 pyamsoft
 * Modified for Wire Guard Tether.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.senposage.wireguardtether

import android.app.Activity
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.annotation.CheckResult
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.pyamsoft.pydroid.theme.PYDroidTheme
import com.pyamsoft.pydroid.ui.haptics.LocalHapticManager
import com.pyamsoft.pydroid.ui.haptics.rememberHapticManager
import com.pyamsoft.pydroid.ui.theme.Theming
import com.pyamsoft.pydroid.ui.uri.LocalExternalUriHandler
import com.pyamsoft.pydroid.ui.uri.rememberExternalUriHandler
import com.pyamsoft.pydroid.util.AppDispatchers

@Composable
@ChecksSdkIntAtLeast(Build.VERSION_CODES.S)
private fun rememberCanUseDynamic(isMaterialYou: Boolean): Boolean {
  return remember(isMaterialYou) { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isMaterialYou }
}

@Composable
@CheckResult
private fun themeColors(
    activity: Activity,
    isDarkMode: Boolean,
    isMaterialYou: Boolean,
): ColorScheme {
  val canUseDynamic = rememberCanUseDynamic(isMaterialYou)

  return remember(
      activity,
      canUseDynamic,
      isDarkMode,
  ) {
    if (isDarkMode) {

      if (canUseDynamic) {
        dynamicDarkColorScheme(activity)
      } else {
        val primary = Color(0xFF68E2B5)
        val onPrimary = Color(0xFF003829)
        val primaryContainer = Color(0xFF03513B)
        val onPrimaryContainer = Color(0xFFA9F4D6)
        val secondary = Color(0xFFB0CDCA)
        val onSecondary = Color(0xFF1C3534)
        val secondaryContainer = Color(0xFF334B4A)
        val onSecondaryContainer = Color(0xFFCCE9E5)
        val tertiary = Color(0xFFE8C274)
        val onTertiary = Color(0xFF3F2E05)
        val tertiaryContainer = Color(0xFF573F0D)
        val onTertiaryContainer = Color(0xFFFFDB96)
        val error = Color(0xFFFFB4AB)
        val errorContainer = Color(0xFF93000A)
        val onError = Color(0xFF690005)
        val onErrorContainer = Color(0xFFFFDAD6)
        val background = Color(0xFF111C1C)
        val onBackground = Color(0xFFDCE6E4)
        val surface = Color(0xFF111C1C)
        val onSurface = Color(0xFFDCE6E4)
        val surfaceVariant = Color(0xFF3E4C4B)
        val onSurfaceVariant = Color(0xFFBECBC9)
        val outline = Color(0xFF899895)
        val inverseOnSurface = Color(0xFF111C1C)
        val inverseSurface = Color(0xFFDCE6E4)
        val inversePrimary = Color(0xFF00664C)
        val surfaceTint = Color(0xFF68E2B5)
        val outlineVariant = Color(0xFF3E4C4B)
        val scrim = Color(0xFF000000)

        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            inversePrimary = inversePrimary,
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            onTertiary = onTertiary,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            error = error,
            errorContainer = errorContainer,
            onError = onError,
            onErrorContainer = onErrorContainer,
            background = background,
            onBackground = onBackground,
            surface = surface,
            onSurface = onSurface,
            inverseSurface = inverseSurface,
            inverseOnSurface = inverseOnSurface,
            surfaceContainerLowest = Color(0xFF0A1515),
            surfaceContainerLow = Color(0xFF152020),
            surfaceContainer = Color(0xFF192424),
            surfaceContainerHigh = Color(0xFF232E2E),
            surfaceContainerHighest = Color(0xFF2D3937),
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onSurfaceVariant,
            outline = outline,
            outlineVariant = outlineVariant,
            surfaceTint = surfaceTint,
            scrim = scrim,
        )
      }
    } else {
      if (canUseDynamic) {
        dynamicLightColorScheme(activity)
      } else {
        val primary = Color(0xFF00664C)
        val onPrimary = Color(0xFFFFFFFF)
        val primaryContainer = Color(0xFFA9F4D6)
        val onPrimaryContainer = Color(0xFF002118)
        val secondary = Color(0xFF4A6361)
        val onSecondary = Color(0xFFFFFFFF)
        val secondaryContainer = Color(0xFFCCE9E5)
        val onSecondaryContainer = Color(0xFF071F1E)
        val tertiary = Color(0xFF755819)
        val onTertiary = Color(0xFFFFFFFF)
        val tertiaryContainer = Color(0xFFFFDB96)
        val onTertiaryContainer = Color(0xFF241700)
        val error = Color(0xFFBA1A1A)
        val errorContainer = Color(0xFFFFDAD6)
        val onError = Color(0xFFFFFFFF)
        val onErrorContainer = Color(0xFF410002)
        val background = Color(0xFFF4FBF9)
        val onBackground = Color(0xFF132020)
        val surface = Color(0xFFF4FBF9)
        val onSurface = Color(0xFF132020)
        val surfaceVariant = Color(0xFFDBE8E5)
        val onSurfaceVariant = Color(0xFF3E4C4B)
        val outline = Color(0xFF6E7C7A)
        val inverseOnSurface = Color(0xFFE8F4F1)
        val inverseSurface = Color(0xFF293636)
        val inversePrimary = Color(0xFF68E2B5)
        val surfaceTint = Color(0xFF00664C)
        val outlineVariant = Color(0xFFBECBC9)
        val scrim = Color(0xFF000000)

        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            inversePrimary = inversePrimary,
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            onTertiary = onTertiary,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            error = error,
            errorContainer = errorContainer,
            onError = onError,
            onErrorContainer = onErrorContainer,
            background = background,
            onBackground = onBackground,
            surface = surface,
            onSurface = onSurface,
            inverseSurface = inverseSurface,
            inverseOnSurface = inverseOnSurface,
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFEDF6F3),
            surfaceContainer = Color(0xFFE7F1EE),
            surfaceContainerHigh = Color(0xFFE0EBE8),
            surfaceContainerHighest = Color(0xFFD9E5E2),
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onSurfaceVariant,
            outline = outline,
            outlineVariant = outlineVariant,
            surfaceTint = surfaceTint,
            scrim = scrim,
        )
      }
    }
  }
}

@Composable
fun ComponentActivity.TFTheme(
    dispatchers: AppDispatchers,
    theme: Theming.Mode,
    isMaterialYou: Boolean,
    content: @Composable () -> Unit,
) {
  val self = this

  val hapticManager =
      rememberHapticManager(
          dispatchers = dispatchers,
      )
  val isDarkMode = theme.getSystemDarkMode()
  val uriHandler = rememberExternalUriHandler()

  PYDroidTheme(
      colorScheme = themeColors(self, isDarkMode, isMaterialYou),
  ) {
    CompositionLocalProvider(
        // We update the LocalContentColor to match our onBackground. This allows the default
        // content color to be more appropriate to the theme background
        LocalContentColor provides MaterialTheme.colorScheme.onBackground,

        // We provide the local haptic manager since PYDroid makes it optional
        LocalHapticManager provides hapticManager,

        // We provide external URI handler
        LocalExternalUriHandler provides uriHandler,

        // And the content, finally
        content = content,
    )
  }
}

@Composable
@CheckResult
fun Theming.Mode.getSystemDarkMode(): Boolean {
  val self = this
  val isDarkMode =
      remember(self) {
        when (self) {
          Theming.Mode.LIGHT -> false
          Theming.Mode.DARK -> true
          Theming.Mode.SYSTEM -> null
        }
      }

  return isDarkMode ?: isSystemInDarkTheme()
}
