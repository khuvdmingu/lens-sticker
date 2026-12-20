package com.personal.lenssticker.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 디자인 토큰. Duo(「발목잡히지마」) 다크 테마를 그대로 따른다 (Scribe 와 같은 값).
 * 색은 여기서만 정한다. 테마는 다크 고정 (사진 코치와 같은 값).
 * 간격 규칙: 4dp 단위(4, 8, 12, 16, 20, 24, 32). 아주 작은 곳만 2dp 단위.
 */
object Ink {
    val Bg = Color(0xFF0F1115)
    val Card = Color(0xFF181B21)
    val Muted = Color(0xFF22262E)
    val Line = Color(0xFF2B3038)

    val Text = Color(0xFFECEEF2)
    val TextSoft = Color(0xFF9AA1AD)
    val TextFaint = Color(0xFF687080)

    /** 화면에서 가장 중요한 단추 하나, 고른 칩 */
    val Primary = Color(0xFF8C9EFF)
    val OnPrimary = Color(0xFF0F1115)
    val Secondary = Color(0xFF252A3D)
    val OnSecondary = Color(0xFFC5CAE9)

    /** 맞췄어요: 초록 모서리, 수평 맞음 */
    val Good = Color(0xFF5FD08F)

    /** 고쳐 볼 것이 있어요: 안내 카드의 왼쪽 점, 기운 수평선 */
    val Warn = Color(0xFFF0B25A)
    val Danger = Color(0xFFFF7B72)

    /** 카메라 위 유리 패널. 뒤가 흐려지지 않는 기기에서도 글이 읽히게 진하게 */
    val Glass = Color(0xFF0F1115).copy(alpha = 0.62f)

    /** 흐림을 못 쓰는 자리(폰을 가로로 들어 돌린 화면)의 유리. 뒤 단추가 비치지 않게 더 진하게 */
    val GlassSolid = Color(0xFF0F1115).copy(alpha = 0.9f)

    /** 상자 없는 단추: 고르지 않은 것은 조금 흐리게 */
    val TextIdle = Color(0xFFECEEF2).copy(alpha = 0.72f)
    val GlassLine = Color.White.copy(alpha = 0.08f)

    /** 3분할 격자 */
    val Grid = Color.White.copy(alpha = 0.28f)
}

/** 카메라 화면 위에 상자 없이 띄우는 글자. 밝은 장면에서도 읽히게 그림자를 깐다 */
val FloatShadow = Shadow(color = Color.Black.copy(alpha = 0.3f), offset = Offset(0f, 0.5f), blurRadius = 3f)

fun TextStyle.floating(): TextStyle = copy(shadow = FloatShadow)

/** 모서리. Duo 의 큰 반지름 + 스쿼클. 아래 큰 단추는 알약 모양 */
object Radii {
    val Card = 28.dp
    val Field = 24.dp
    val Sheet = 38.dp
    val Chip = 20.dp
    const val SMOOTHING = 0.6f
}

/** 글자 크기. 화면 글은 모두 왼쪽 정렬, 해요체, 가운뎃점 없이 */
object Type {
    val Display = TextStyle(color = Ink.Text, fontSize = 26.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
    val Title = TextStyle(color = Ink.Text, fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
    val Body = TextStyle(color = Ink.Text, fontSize = 16.sp, lineHeight = 25.sp)
    val Soft = TextStyle(color = Ink.TextSoft, fontSize = 14.sp, lineHeight = 21.sp)
    val Meta = TextStyle(color = Ink.TextSoft, fontSize = 13.sp, lineHeight = 18.sp)
    val Label = TextStyle(color = Ink.Text, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    val Section = TextStyle(color = Ink.TextFaint, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)

    /** 카메라 위 숫자 (ISO, 셔터) */
    val Readout = TextStyle(color = Ink.Text, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
}
