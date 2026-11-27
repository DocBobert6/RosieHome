/*
 * Copyright 2022, Lawnchair
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.lawnchair.ui.preferences.destinations

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import com.android.launcher3.R

/**
 * Rosie Home Stage 1 (Sense-lock): the Rosie dock is always present with the Sense
 * layout. The dock background, size/height, row count, page count and remove-dock
 * controls were removed; their values stay at the built-in defaults
 * (hotseat on, 1 row, 1 page, device-default columns). The search bar stays
 * toggleable via the dock search settings (hotseat mode: Lawnchair/Google search
 * shows it, Disabled hides it while the dock icons stay).
 */
@Composable
fun DockPreferences(modifier: Modifier = Modifier) {
    val prefs2 = preferenceManager2()

    PreferenceLayout(
        label = stringResource(id = R.string.dock_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        SearchBarPreference(SearchRoute.DOCK_SEARCH)
        PreferenceGroup(heading = stringResource(id = R.string.icons)) {
            SwitchPreference(
                adapter = prefs2.enableLabelInDock.getAdapter(),
                label = stringResource(id = R.string.show_labels),
            )
        }
    }
}
