package com.personal.lenssticker

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.lifecycleScope
import com.personal.lenssticker.data.Store
import com.personal.lenssticker.detect.PhotoScanner
import com.personal.lenssticker.place.GatePlace
import com.personal.lenssticker.ui.AboutScreen
import com.personal.lenssticker.ui.CheckScreen
import com.personal.lenssticker.ui.GateScreen
import com.personal.lenssticker.ui.HomeScreen
import com.personal.lenssticker.ui.Ink
import com.personal.lenssticker.ui.StateWidget
import com.personal.lenssticker.ui.SettingsScreen
import com.personal.lenssticker.ui.SpotScreen
import kotlinx.coroutines.launch

/** 화면: 홈 → 장소 하나, 경로 전체, 덮임 확인, 앱 설명, 설정 */
private enum class Route { HOME, SPOT, GATE, CHECK, ABOUT, SETTINGS }

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN = "open"
        const val OPEN_CHECK = "check"
    }

    private val route = mutableStateOf(Route.HOME)

    /** 고칠 장소. 비어 있으면 새로 더하기 */
    private var spotId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Ink.Bg.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Ink.Bg.toArgb()),
        )
        super.onCreate(savedInstanceState)
        Store.initMediaCursor(this)
        Sticker.rearm(this)
        handle(intent)
        setContent {
            val r by route
            when (r) {
                Route.HOME -> HomeScreen(
                    onSettings = { route.value = Route.SETTINGS },
                    onSpot = { id ->
                        spotId = id
                        route.value = Route.SPOT
                    },
                    onGate = { route.value = Route.GATE },
                    onCheck = { route.value = Route.CHECK },
                    onAbout = { route.value = Route.ABOUT },
                )
                Route.SPOT -> SpotScreen(spotId, onBack = { route.value = Route.HOME })
                Route.GATE -> GateScreen(onBack = { route.value = Route.HOME })
                Route.CHECK -> CheckScreen(onBack = { route.value = Route.HOME })
                Route.ABOUT -> AboutScreen(onBack = { route.value = Route.HOME })
                Route.SETTINGS -> SettingsScreen(onBack = { route.value = Route.HOME })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        // 놓친 사진이 있는지 훑고 울타리를 맞춘다 (사진 감지 작업이 막혔을 때를 대비)
        lifecycleScope.launch {
            PhotoScanner.scan(applicationContext)
            GatePlace.sync(applicationContext)
            StateWidget.refresh(applicationContext)
        }
    }

    private fun handle(i: Intent?) {
        if (i?.getStringExtra(EXTRA_OPEN) == OPEN_CHECK) route.value = Route.CHECK
    }
}
