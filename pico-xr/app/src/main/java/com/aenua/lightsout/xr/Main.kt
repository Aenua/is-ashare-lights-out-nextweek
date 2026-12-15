package com.aenua.lightsout.xr

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aenua.lightsout.xr.ui.stage.DebateReportWindowScreen
import com.aenua.lightsout.xr.ui.stage.DebateWorkbenchWindowScreen
import com.aenua.lightsout.xr.ui.stage.ImmersiveDebateStageScreen
import com.aenua.lightsout.xr.ui.stage.MixedResearchStageScreen
import com.aenua.lightsout.xr.ui.stage.WidgetCatalogWindowScreen
import com.aenua.lightsout.xr.ui.windows.CenterMarketScreen
import com.aenua.lightsout.xr.ui.windows.LeftWatchlistScreen
import com.aenua.lightsout.xr.ui.windows.RightNewsScreen
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.Brightness
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.Immersion
import com.pico.spatial.ui.foundation.dsl.Placement
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage
import com.pico.spatial.ui.foundation.dsl.VolumeAlignment
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.foundation.dsl.WorldScale
import com.pico.spatial.ui.platform.ability.UpperLimbRenderMode
import com.pico.spatial.ui.platform.resize.CaptionBarType
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import com.pico.spatial.ui.platform.resize.VolumeBasePanelType

const val CONTAINER_CENTER_MARKET = "CenterMarketWindow"
const val CONTAINER_LEFT_WATCHLIST = "LeftWatchlistWindow"
const val CONTAINER_RIGHT_NEWS = "RightNewsWindow"
const val CONTAINER_DEBATE_WORKBENCH = "DebateWorkbenchWindow"
const val CONTAINER_DEBATE_REPORT = "DebateReportWindow"
const val CONTAINER_WIDGET_CATALOG = "WidgetCatalogWindow"
const val STAGE_IMMERSIVE_DEBATE = "ImmersiveDebateStage"
const val STAGE_MIXED_RESEARCH = "MixedResearchStage"

const val TAG_LEFT_WATCHLIST = "left-watchlist"
const val TAG_RIGHT_NEWS = "right-news"
const val TAG_DEBATE_WORKBENCH = "debate-workbench"
const val TAG_DEBATE_REPORT = "debate-report"
const val TAG_WIDGET_CATALOG = "widget-catalog"

val ALL_COMPANION_WINDOW_IDS = listOf(
    CONTAINER_LEFT_WATCHLIST,
    CONTAINER_RIGHT_NEWS,
    CONTAINER_DEBATE_WORKBENCH,
    CONTAINER_DEBATE_REPORT,
    CONTAINER_WIDGET_CATALOG,
)

/**
 * Spatial Multi-Screen Entrypoint (`大A下周关灯吗` PICO OS 6 Native App):
 * - Auto-opens 3-Screen Cockpit on launch:
 *   - Center (`CenterMarketWindow`, `1280×820 dp`)
 *   - Left (`LeftWatchlistWindow`, `330×820 dp`, `Placement.left`)
 *   - Right (`RightNewsWindow`, `380×820 dp`, `Placement.right`)
 * - Draggable, Non-Occluded Near-Ground Workbench (`DebateWorkbenchWindow`, `1220×256 dp`, `Placement.bottom`,
 *   `CaptionBarType.Default` always-on native 6DoF spatial drag bar) + Expandable Editorial Magazine Report
 *   (`DebateReportWindow`, `980×620 dp`, foreground focus, freely draggable).
 * - Draggable 45-Source Widget Catalog (`WidgetCatalogWindow`, `780×620 dp`) + `StageStyle.Mixed` 3D Room-Anchored Widgets.
 * - Closing `CenterMarketWindow` synchronously closes all companion windows and any active Stage.
 */
fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        // 1. Mid-Ground Center Primary Market Window (Default Launch Container)
        DefaultWindowContainer {
            PicoTheme {
                Box(
                    modifier = Modifier.windowConstraints(
                        minWidth = 920.dp,
                        minHeight = 620.dp,
                    )
                ) {
                    CenterMarketScreen()
                }
            }
        }

        // 2. Mid-Ground Left Watchlist & Multi-Select Switcher Window (Compact 330dp Apple Stocks Rail)
        WindowContainer(
            id = CONTAINER_LEFT_WATCHLIST,
            form = Form.Planar,
            properties = {
                defaultSize = WindowContainerSize(width = 330.dp, height = 820.dp)
                resizeType = ContainerResizeType.ContentMinSize
                worldScale = WorldScale.Dynamic
                defaultCaptionBarType = CaptionBarType.AutomaticHide
                enableMaterialBackground = false
                placement = {
                    val anchor = containers.firstOrNull { it.id == CONTAINER_CENTER_MARKET }
                        ?: containers.firstOrNull()
                    if (anchor != null) Placement.left(anchor, offset = 16.dp) else Placement.none()
                }
            },
        ) {
            PicoTheme {
                Box(
                    modifier = Modifier.windowConstraints(
                        minWidth = 280.dp,
                        minHeight = 560.dp,
                    )
                ) {
                    LeftWatchlistScreen()
                }
            }
        }

        // 3. Mid-Ground Right Announcements, Stock News & CLS Telegraph Window (Compact 380dp Drawer)
        WindowContainer(
            id = CONTAINER_RIGHT_NEWS,
            form = Form.Planar,
            properties = {
                defaultSize = WindowContainerSize(width = 380.dp, height = 820.dp)
                resizeType = ContainerResizeType.ContentMinSize
                worldScale = WorldScale.Dynamic
                defaultCaptionBarType = CaptionBarType.AutomaticHide
                enableMaterialBackground = false
                placement = {
                    val anchor = containers.firstOrNull { it.id == CONTAINER_CENTER_MARKET }
                        ?: containers.firstOrNull()
                    if (anchor != null) Placement.right(anchor, offset = 16.dp) else Placement.none()
                }
            },
        ) {
            PicoTheme {
                Box(
                    modifier = Modifier.windowConstraints(
                        minWidth = 310.dp,
                        minHeight = 560.dp,
                    )
                ) {
                    RightNewsScreen()
                }
            }
        }

        // 4. Near-Ground Direct-Hand-Touch Prediction Deck Workbench (`Form.Volumetric` + `VolumeAlignment.Tilted` + `WorldScale.Fixed`)
        //    Transparent upper volume + bottom-front (`Alignment.BottomCenter` + `+Z`) card console places the deck naturally
        //    at near-desk hand reach without blocking the Center K-line curve!
        WindowContainer(
            id = CONTAINER_DEBATE_WORKBENCH,
            form = Form.Volumetric,
            properties = {
                defaultSize = WindowContainerSize(width = 960.dp, height = 560.dp, depth = 480.dp)
                resizeType = ContainerResizeType.ContentMinSize
                volumeAlignment = VolumeAlignment.Tilted
                defaultVolumeBasePanelType = VolumeBasePanelType.Default
                worldScale = WorldScale.Fixed
                enableMaterialBackground = false
                placement = { Placement.none() }
            },
        ) {
            PicoTheme {
                Box(
                    modifier = Modifier.windowConstraints(
                        minWidth = 820.dp,
                        minHeight = 460.dp,
                        minDepth = 360.dp,
                    )
                ) {
                    DebateWorkbenchWindowScreen()
                }
            }
        }

        // 5. Near-Ground Prediction Report Popup Window (`Form.Volumetric` + `VolumeAlignment.Tilted` + `WorldScale.Fixed`)
        //    Opens right in the near-ground in front of the user when tapping any completed prediction card or live run card!
        WindowContainer(
            id = CONTAINER_DEBATE_REPORT,
            form = Form.Volumetric,
            properties = {
                defaultSize = WindowContainerSize(width = 1040.dp, height = 700.dp, depth = 400.dp)
                resizeType = ContainerResizeType.ContentMinSize
                volumeAlignment = VolumeAlignment.Tilted
                defaultVolumeBasePanelType = VolumeBasePanelType.Default
                worldScale = WorldScale.Fixed
                enableMaterialBackground = false
                placement = { Placement.none() }
            },
        ) {
            PicoTheme {
                Box(
                    modifier = Modifier.windowConstraints(
                        minWidth = 820.dp,
                        minHeight = 520.dp,
                        minDepth = 340.dp,
                    )
                ) {
                    DebateReportWindowScreen()
                }
            }
        }

        // 6. Draggable 45-Source Spatial Widget Catalog Window (Foreground focus, spawns 3D widgets in Mixed Stage)
        WindowContainer(
            id = CONTAINER_WIDGET_CATALOG,
            form = Form.Planar,
            properties = {
                defaultSize = WindowContainerSize(width = 780.dp, height = 620.dp)
                resizeType = ContainerResizeType.ContentMinSize
                worldScale = WorldScale.Dynamic
                defaultCaptionBarType = CaptionBarType.Default
                enableMaterialBackground = false
                placement = { Placement.none() }
            },
        ) {
            PicoTheme {
                Box(
                    modifier = Modifier.windowConstraints(
                        minWidth = 640.dp,
                        minHeight = 480.dp,
                    )
                ) {
                    WidgetCatalogWindowScreen()
                }
            }
        }

        // 7. Tab 2 (`推演`): Darkened Immersive Spotlight Stage (`40 cm` Frameless Individual Cards + Overhead Dynamic Beam)
        Stage(
            id = STAGE_IMMERSIVE_DEBATE,
            immersion = Immersion(82, 0, 100),
            brightness = Brightness.Dark,
            upperLimbRenderMode = UpperLimbRenderMode.Visible,
        ) {
            PicoTheme {
                ImmersiveDebateStageScreen()
            }
        }

        // 8. Tab 3 (`空间组件`): Normal Real-World VST Stage (Multi-Stock 45-Source Draggable & WorldAnchor-Pinned Cards)
        Stage(
            id = STAGE_MIXED_RESEARCH,
            immersion = Immersion.Default,
            brightness = Brightness.Automatic,
            upperLimbRenderMode = UpperLimbRenderMode.Visible,
        ) {
            PicoTheme {
                MixedResearchStageScreen()
            }
        }
    }
