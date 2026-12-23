package com.personal.lenssticker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.personal.lenssticker.BuildConfig
import com.personal.lenssticker.data.Kind

/** 앱 설명. 흐름 네 단계, 켜짐 색, 뗀 걸 아는 법, 알림, 확인, 장소, 이럴 땐, 배터리와 개인정보 */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    BackHandler { onBack() }
    Column(
        Modifier
            .fillMaxSize()
            .background(Ink.Bg)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .page()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        TopBar("앱 설명", onBack)
        VGap(8.dp)

        CardBox {
            Txt("📸 렌즈 스티커는", Type.Title)
            VGap(8.dp)
            Txt("카메라 보안 스티커를 뗀 걸 알아채고, 평일 회사 가는 길에 다시 붙이라고 진동으로 알려 주는 앱이에요.", Type.Soft)
            VGap(16.dp)
            Step(1, "📸", "카메라로 찍어요", "스티커를 떼고 사진이나 영상을 찍으면")
            Step(2, "🔔", "뗀 걸로 알아요", "앱이 저절로 켜져요. 따로 누를 건 없어요")
            Step(3, "🚌", "회사 가는 길에 울려요", "평일 정해 둔 시간에 장소마다 진동이 와요")
            Step(4, "✅", "붙이고 꺼요", "알림의 붙였어요 한 번이면 오늘 알림이 모두 꺼져요")
        }
        VGap(12.dp)

        CardBox {
            Txt("🚦 켜졌는지 한눈에", Type.Title)
            VGap(4.dp)
            Txt("앱 맨 위 배너와 홈 화면 위젯이 같은 색으로 보여 줘요.", Type.Soft)
            VGap(8.dp)
            ColorRow(Ink.TextSoft, "🔒 꺼짐", "스티커가 붙어 있어요")
            ColorRow(Ink.Warn, "🔔 켜짐", "뗐어요. 출근길에 알려요")
            ColorRow(Ink.Primary, "🚌 보는 중", "지금 회사 가는 길을 보고 있어요")
            ColorRow(Ink.Danger, "🚨 붙여 주세요", "게이트까지 알렸어요. ⚠️ 확인 필요도 이 색이에요")
            VGap(4.dp)
            Txt("위젯의 ✅ 붙였어요를 누르면 앱을 안 열고 바로 꺼요.", Type.Meta)
        }
        VGap(12.dp)

        CardBox {
            Txt("🔎 뗀 걸 아는 법", Type.Title)
            VGap(8.dp)
            IconRow("✅", "세는 것", "카메라 앱으로 직접 찍은 사진과 영상이에요. 폰 기종은 가리지 않아요.")
            IconRow("⏭", "안 세는 것", "다운로드, 스크린샷, 화면 녹화, 메신저로 받은 사진, 갤러리에서 고친 사본, 찍은 지 30분 지난 사진이에요.")
            IconRow("🌑", "까만 사진", "붙인 채 찍혔을 수도, 밤에 찍었을 수도 있어요. 처음에는 🌙 밤이면 뗀 걸로 보고, 낮이면 알림으로 물어봐요. ⚙️ 설정에서 바꿔요.")
            IconRow("🤳", "앞과 뒤", "셀카면 앞 카메라, 아니면 뒤 카메라로 짐작해요.")
            IconRow("✋", "직접 바꾸기", "홈의 뗐어요, 붙였어요로 언제든 바꿔요.")
        }
        VGap(12.dp)

        CardBox {
            Txt("🚌 회사 가는 길 알림", Type.Title)
            VGap(4.dp)
            Txt("뗀 날에는 아래 장소를 지날 때 차례로 한 번씩 알려요. 안으로 갈수록 세게 울려요.", Type.Soft)
            VGap(8.dp)
            listOf(
                Kind.EARLY to "셔틀이 지나는 곳. 미리 챙기라고 가볍게 톡 톡",
                Kind.ENTRY to "회사 입구 쪽. 거의 다 왔다고 톡톡 톡톡",
                Kind.FOOD to "다른 건물에서 밥 받을 때. 들른 날만, 나오면서 붙이라고",
                Kind.TOWER to "타워 안. 게이트 전에 붙이라고 뚜우 뚜우",
                Kind.GATE to "게이트 앞. 가장 세게 울리고 3분 뒤 한 번 더",
            ).forEach { (k, text) -> IconRow(k.emoji, k.label, text) }
            VGap(4.dp)
            Hairline()
            VGap(4.dp)
            IconRow("📳", "진동만", "소리는 없어요. 무음 모드에서도 울리고 갤럭시 워치로도 가요.")
            IconRow("📶", "건물 안", "위치가 흐리면 저장한 와이파이로 알아봐요. 그래도 모르면 타워 알림 2분 뒤에 게이트 알림을 보내요.")
            IconRow("🕘", "시간대", "아침과 점심처럼 시간대를 나누면 시간대마다 처음부터 다시 알려요.")
        }
        VGap(12.dp)

        CardBox {
            Txt("⚡ 알림에서 바로", Type.Title)
            VGap(8.dp)
            IconRow("✅", "붙였어요", "붙음으로 바꾸고 오늘 남은 알림과 위치 보기를 모두 꺼요.")
            IconRow("⏭", "타워에서 붙일게요", "타워 전까지 조용히 하고, 타워와 게이트에서만 알려요.")
            IconRow("🔍", "확인", "덮였는지 확인하는 화면을 열어요.")
            IconRow("📸", "뗐어요", "까만 사진을 물어볼 때 눌러요. 떼고 찍은 걸로 켜져요.")
        }
        VGap(12.dp)

        CardBox {
            Txt("🔒 붙었는지 확인", Type.Title)
            VGap(4.dp)
            Txt("폰을 세워 들고 좌우로 천천히 돌리면 끝나요.", Type.Soft)
            VGap(8.dp)
            IconRow("🔄", "돌린 각도", "자이로로 얼마나 돌렸는지 재요.")
            IconRow("📷", "카메라 밝기와 무늬", "앞과 뒤 카메라마다 돌려도 그대로 까만지 봐요.")
            IconRow("📖", "접는 폰", "앞 카메라가 화면마다 하나씩 있어서 접은 채로 한 번, 펼친 채로 한 번 봐요.")
            IconRow("💡", "주변 밝기", "조도 센서로 잰 밝기와 카메라가 본 밝기를 견줘요.")
            IconRow("🙈", "화면은 안 봐요", "카메라 화면을 띄우지도 저장하지도 않아요.")
        }
        VGap(12.dp)

        CardBox {
            Txt("🗺 장소 정하기", Type.Title)
            VGap(8.dp)
            IconRow("➕", "더하기, 고치기", "홈에서 장소 더하기를 누르거나 장소 줄을 눌러요. 종류, 이름, 반경, 요일과 시간대를 한 곳씩 정해요.")
            IconRow("📍", "그 자리에서 기록", "서서 누르면 바깥은 30초, 건물 안은 45초 동안 GPS 위치와 주변 와이파이를 모아 평균 내요. 모으는 동안 무엇을 받는지 보여 줘요.")
            IconRow("🔍", "지도", "두 손가락으로 벌리거나 두 번 누르면 커져요. 점을 누르면 이름이 보여요. 번호는 아래 목록과 같아요.")
            IconRow("🎯", "지금 여기서 재기", "경로 전체와 와이파이 화면에 있어요. 그 자리에서 GPS와 와이파이로 어느 장소가 잡히는지 봐요.")
        }
        VGap(12.dp)

        CardBox {
            Txt("❓ 이럴 땐", Type.Title)
            VGap(8.dp)
            IconRow("😶", "찍었는데 안 켜져요", "⚙️ 설정의 📸 사진 감지 점검에서 사진마다 왜 넘겼는지 봐요.")
            IconRow("🙃", "붙인 채 찍었는데 켜졌어요", "알림의 ✅ 아직 붙어 있어요나 홈의 붙였어요를 눌러요.")
            IconRow("🏠", "오늘은 재택이에요", "⚙️ 설정의 😴 오늘은 쉬어요를 눌러요. 오늘 하루만 꺼져요.")
            IconRow("🔕", "게이트에서 안 울려요", "그 자리에서 🎯 지금 여기서 재기를 해 보고, 장소를 다시 기록해요.")
        }
        VGap(12.dp)

        CardBox {
            Txt("🔋 배터리와 🙈 개인정보", Type.Title)
            VGap(8.dp)
            IconRow("💤", "평소에는 쉬어요", "새 사진이 들어올 때만 잠깐 깨요.")
            IconRow("📍", "위치는 필요할 때만", "뗐고, 평일 알림 시간이고, 회사 2.5km 안일 때만 봐요. 길어도 50분이면 꺼요.")
            IconRow("🏖", "주말은 쉬어요", "주말에는 위치를 보지 않아요.")
            IconRow("🚫", "인터넷 없음", "인터넷 권한이 아예 없어요. 사진, 위치, 와이파이 목록은 폰 밖으로 안 나가요.")
            IconRow("📵", "백업에서도 빠져요", "폰을 바꿔도 옮겨지지 않아요. 지도도 인터넷 없이 그려요.")
        }
        VGap(4.dp)
        Txt("버전 ${BuildConfig.VERSION_NAME}", Type.Meta, color = Ink.TextFaint, modifier = Modifier.padding(horizontal = 4.dp))
        VGap(24.dp)
    }
}

/** 흐름 한 단계: 둥근 바탕 위 아이콘, 번호 붙은 제목, 한 줄 설명 */
@Composable
private fun Step(n: Int, emoji: String, title: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Ink.Muted), contentAlignment = Alignment.Center) {
            Txt(emoji, Type.Title)
        }
        HGap(12.dp)
        Column(Modifier.weight(1f)) {
            Txt("$n. $title", Type.Label)
            Txt(text, Type.Meta)
        }
    }
}

/** 아이콘 한 줄: 왼쪽 아이콘, 오른쪽 제목과 설명 */
@Composable
private fun IconRow(emoji: String, title: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Txt(emoji, Type.Body, modifier = Modifier.width(32.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, Type.Label)
            Txt(text, Type.Meta)
        }
    }
}

/** 색 한 줄: 배너와 위젯 색 점, 이름, 뜻 */
@Composable
private fun ColorRow(color: Color, title: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(32.dp)) { Dot(color, size = 12.dp) }
        Column(Modifier.weight(1f)) {
            Txt(title, Type.Label)
            Txt(text, Type.Meta)
        }
    }
}
