package com.aenua.lightsout.xr

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aenua.lightsout.xr.ui.stage.FullSpaceDebateStageScreen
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
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.foundation.dsl.WorldScale
import com.pico.spatial.ui.platform.ability.UpperLimbRenderMode
import com.pico.spatial.ui.platform.resize.CaptionBarType
import com.pico.spatial.ui.platform.resize.ContainerResizeType

const val CONTAINER_CENTER_MARKET = "CenterMarketWindow"
const val CONTAINER_LEFT_WATCHLIST = "LeftWatchlistWindow"
const val CONTAINER_RIGHT_NEWS = "RightNewsWindow"
const val CONTAINER_DEBATE_WORKBENCH = "DebateWorkbenchWindow"
const val CONTAINER_DEBATE_REPORT = "DebateReportWindow"
const val STAGE_IMMERSIVE_DEBATE = "ImmersiveDebateStage"

const val TAG_LEFT_WATCHLIST = "left-watchlist"
const val TAG_RIGHT_NEWS = "right-news"
const val TAG_DEBATE_WORKBENCH = "debate-workbench"
const val TAG_DEBATE_REPORT = "debate-report"

const val SCREEN_PRIMARY = "board-primary"
const val MAX_MARKET_SCREENS = 5

val ALL_COMPANION_WINDOW_IDS = listOf(
    CONTAINER_LEFT_WATCHLIST,
    CONTAINER_RIGHT_NEWS,
)

/**
 * Spatial Multi-Screen Entrypoint (`大A下周关灯吗` PICO OS 6 Native App):
 * - Pure Shared Space (`DefaultWindowContainer` + hardware-verified `Augment` cockpit):
 *   - Left (`LeftWatchlistScreen`, `330×820 dp`)
 *   - Center (`CenterMarketScreen`, `1280×820 dp` / `1..5` Morandi multi-board arc)
 *   - Right (`RightNewsScreen`, `380×820 dp` in `自选` mode)
 * - Entering `推演` keeps Left Watchlist & Center Main Window live and unobstructed while floating
 *   a crisp 1:1 desktop-style side-by-side prediction card row (`+` card + flat record cards) in front.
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

        // 2. Mid-Ground Left Watchlist Window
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

        // 3. Mid-Ground Right Announcements, Stock News & CLS Telegraph Window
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

        // 4. Full-Space Dimmed VST Debate Stage (`推演`):
        //    Floating Watchlist Stock Spatial Components + Near-Field Open-Hand Air-Flick Prediction Cards
        Stage(
            id = STAGE_IMMERSIVE_DEBATE,
            immersion = Immersion.Default,
            brightness = Brightness.Dim,
            upperLimbRenderMode = UpperLimbRenderMode.Visible,
        ) {
            PicoTheme {
                FullSpaceDebateStageScreen()
            }
        }
    }
