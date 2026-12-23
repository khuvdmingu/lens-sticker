package com.personal.lenssticker.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** 눌렀다 떼면 살짝 눌렸다 튕기는 공통 누름 효과 (Duo, 사진 코치와 같은 느낌) */
@Composable
fun Modifier.press(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val click by rememberUpdatedState(onClick)
    if (!enabled) return this
    return this
        .graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
        .pointerInput(Unit) {
            detectTapGestures(
                onPress = {
                    scope.launch { scale.animateTo(0.96f, spring(stiffness = 900f)) }
                    tryAwaitRelease()
                    scope.launch { scale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 500f)) }
                },
                onTap = { click() },
            )
        }
}

/** 글자. 넘치면 말줄임 */
@Composable
fun Txt(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = if (color == Color.Unspecified) style else style.copy(color = color),
        overflow = TextOverflow.Ellipsis,
        maxLines = maxLines,
    )
}

enum class Tone { PRIMARY, SECONDARY, GHOST }

/** 큰 알약 단추 */
@Composable
fun PillButton(
    label: String,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.SECONDARY,
    enabled: Boolean = true,
    height: Dp = 52.dp,
    onClick: () -> Unit,
) {
    val bg = when (tone) {
        Tone.PRIMARY -> Ink.Primary
        Tone.SECONDARY -> Ink.Secondary
        Tone.GHOST -> Color.Transparent
    }
    val fg = when (tone) {
        Tone.PRIMARY -> Ink.OnPrimary
        Tone.SECONDARY -> Ink.OnSecondary
        Tone.GHOST -> Ink.TextSoft
    }
    Row(
        modifier
            .dim(!enabled)
            .press(enabled, onClick)
            .height(height)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, Color.White.copy(alpha = if (tone == Tone.GHOST) 0f else 0.05f), CircleShape)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Txt(label, Type.Label, color = fg, maxLines = 1)
    }
}

/** 작은 글자 단추 (누르는 넓이 40dp 넘게) */
@Composable
fun LinkButton(label: String, modifier: Modifier = Modifier, color: Color = Ink.OnSecondary, onClick: () -> Unit) {
    Box(
        modifier
            .press(onClick = onClick)
            .clip(CircleShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Txt(label, Type.Label.copy(fontSize = 14.sp), color = color, maxLines = 1)
    }
}

/** 고르기 칩 */
@Composable
fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .press(onClick = onClick)
            .clip(CircleShape)
            .background(if (selected) Ink.Primary else Ink.Muted)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Txt(label, Type.Label.copy(fontSize = 14.sp), color = if (selected) Ink.OnPrimary else Ink.Text, maxLines = 1)
    }
}

/** 묶음 카드: 선 대신 바탕 한 단계 + 여백 */
@Composable
fun CardBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = remember { SquircleShape(Radii.Card, Radii.SMOOTHING) }
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Ink.Card)
            .padding(20.dp),
        content = content,
    )
}

/** 상태 점 (초록 붙음, 주황 뗌, 빨강 보임) */
@Composable
fun Dot(color: Color, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    Box(modifier.size(size).clip(CircleShape).background(color))
}

/** 0~1 막대 */
@Composable
fun Bar(value: Float, color: Color, modifier: Modifier = Modifier) {
    val v = value.coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Ink.Muted),
    ) {
        Box(
            Modifier
                .fillMaxWidth(v)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(color),
        )
    }
}

/** 위 줄: 뒤로 가기 + 제목 */
@Composable
fun TopBar(title: String, onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .press(onClick = onBack)
                .size(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Ic.ArrowBack)
        }
        HGap(4.dp)
        Txt(title, Type.Title, maxLines = 1)
    }
}

/** 얇은 나눔 줄 */
@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Ink.Line))
}

/** 넓은 화면(펼친 폴더블, 태블릿)에서는 줄이 너무 길어지지 않게 가운데 600dp 만 쓴다. 보통 폰은 그대로 */
fun Modifier.page(): Modifier = this.wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 600.dp).fillMaxWidth()

/** 조금 흐리게 (못 쓰는 단추) */
fun Modifier.dim(on: Boolean): Modifier = if (on) this.alpha(0.4f) else this

/** 가로 간격 */
@Composable
fun HGap(w: Dp) = Spacer(Modifier.width(w))

/** 세로 간격 */
@Composable
fun VGap(h: Dp) = Spacer(Modifier.height(h))
