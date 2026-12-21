package com.personal.lenssticker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.personal.lenssticker.BuildConfig
import com.personal.lenssticker.data.Kind

/** 앱 설명. 무엇을 하고, 언제 울리고, 무엇을 안 하는지 */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    BackHandler { onBack() }
    Column(
        Modifier
            .fillMaxSize()
            .background(Ink.Bg)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        TopBar("앱 설명", onBack)
        VGap(8.dp)
        Section(
            "📸 렌즈 스티커는",
            "카메라 보안 스티커를 뗀 걸 알아채고, 평일 아침 회사 가는 길에 다시 붙이라고 진동으로 알려 주는 앱이에요. " +
                "붙인 뒤에는 카메라가 정말 덮였는지도 확인해 줘요.",
        )
        Section(
            "🔎 뗀 걸 아는 법",
            "카메라 앱으로 직접 찍은 사진이나 영상(카메라 폴더)이 들어오면 스티커를 뗀 걸로 봐요. 폰 기종은 가리지 않아요. " +
                "다운로드, 스크린샷, 화면 녹화, 메신저로 받은 사진, 갤러리에서 고친 사본, 찍은 지 30분 지난 사진, 스티커를 붙인 채 찍혀 까만 사진은 빼요. " +
                "안 켜지면 ⚙️ 설정의 '사진 감지 점검'에서 사진마다 왜 넘겼는지 볼 수 있어요. " +
                "셀카면 앞 카메라, 아니면 뒤 카메라로 짐작해요. 홈의 '뗐어요'로 직접 바꿔도 돼요.",
        )
        Section(
            "⚙️ 설정",
            "😴 오늘은 쉬어요(재택, 휴가인 날 하루만 끄기), 알림 요일과 시간대, 게이트 알릴 거리, 장소별 알림 켜고 끄기, 게이트 다시 울림, " +
                "진동 세기, 알림 줄의 켜짐 표시, 사진 감지 점검, 권한과 배터리 목록이 있어요.",
        )
        Section(
            "🔔 켜졌는지 한눈에",
            "앱 맨 위 배너와 홈 화면 위젯이 같은 색으로 알려 줘요. 🔒 회색은 꺼짐(붙어 있어요), 🔔 노랑은 켜짐(출근길에 알려요), " +
                "🚌 파랑은 지금 회사 가는 길을 보는 중, 🚨 빨강은 붙여 달라는 뜻이에요. 켜져 있으면 위젯의 ✅ 붙였어요로 바로 꺼요.",
        )
        CardBox {
            Txt("🚌 회사 가는 길 알림", Type.Title)
            VGap(8.dp)
            Txt("스티커를 떼면, 정해 둔 요일과 시간대에 아래 장소를 지날 때 차례로 한 번씩 알려요. 아침과 점심처럼 시간대를 나누면 시간대마다 처음부터 다시 알려요.", Type.Soft)
            VGap(12.dp)
            listOf(
                Kind.EARLY to "셔틀이 지나는 곳. 미리 챙기라고 가볍게 톡 톡",
                Kind.ENTRY to "회사 입구 쪽. 거의 다 왔다고 톡톡 톡톡",
                Kind.FOOD to "다른 건물에서 밥 받을 때. 들른 날만, 나오면서 붙이라고",
                Kind.TOWER to "타워 안. 게이트 전에 붙이라고 뚜우 뚜우",
                Kind.GATE to "게이트 앞. 가장 세게 울리고 3분 뒤 한 번 더 (설정에서 바꿔요)",
            ).forEach { (k, text) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Txt(k.emoji, Type.Body, modifier = Modifier.width(32.dp))
                    Column(Modifier.weight(1f)) {
                        Txt(k.label, Type.Label)
                        Txt(text, Type.Meta)
                    }
                }
            }
            VGap(8.dp)
            Txt(
                "소리는 없고 늘 진동만 와요. 무음 모드에서도 울리고, 갤럭시 워치로도 가요. " +
                    "건물 안이라 위치가 흐리면 저장해 둔 와이파이 목록으로 알아봐요. 회사 와이파이 이름을 정해 두면 그 와이파이만 비교하고, 세게 보이면 건물 안인 걸 알아요. " +
                    "그래도 모르면 타워 알림 2분 뒤에 게이트 알림을 보내요.",
                Type.Meta,
            )
        }
        VGap(12.dp)
        Section(
            "⚡ 알림에서 바로",
            "✅ 붙였어요: 바로 붙음으로 바꾸고 오늘 남은 알림과 위치 보기를 모두 꺼요.\n" +
                "⏭ 타워에서 붙일게요: 오늘은 타워 전까지 조용히 하고, 타워와 게이트에서만 알려요.\n" +
                "🔍 확인: 덮임 확인 화면을 열어요.",
        )
        Section(
            "🔒 붙었는지 확인",
            "폰을 세워 들고 좌우로 돌리면, 자이로로 돌린 각도를 재고 카메라마다 밝기와 무늬가 바뀌는지 봐요. " +
                "조도 센서로 잰 주변 밝기와 카메라 노출도 비교해요. 카메라 화면은 띄우지도 저장하지도 않아요.",
        )
        Section(
            "🗺 장소 더하기, 고치기",
            "홈에서 '장소 더하기'를 누르거나 장소 줄을 누르면 종류, 이름, 위치, 반경, 요일과 시간대, 켜고 끄기를 한 곳씩 정해요. " +
                "그 자리에 서서 '지금 이 자리로 기록하기'를 누르면 바깥은 30초, 건물 안은 45초 동안 위치를 모아 평균 내고 와이파이 목록도 저장해요. " +
                "시간을 따로 정하지 않은 장소는 설정의 전체 시간을 따라요. 한꺼번에 넣거나 되돌리는 건 '경로 전체와 와이파이'에서 해요.",
        )
        Section(
            "🔋 배터리",
            "평소에는 아무것도 하지 않다가 새 사진이 들어올 때만 잠깐 깨요. 위치는 스티커를 뗀 상태이고 평일 알림 시간이며 " +
                "회사 2.5km 안일 때만 보고, 길어도 50분이면 꺼요. 주말에는 위치를 보지 않아요.",
        )
        Section(
            "🙈 개인정보",
            "인터넷 권한이 아예 없어요. 사진, 위치, 와이파이 목록은 폰 밖으로 나가지 않고, 백업에서도 빠져요. " +
                "그림 지도도 인터넷 없이 그려요.",
        )
        VGap(4.dp)
        Txt("버전 ${BuildConfig.VERSION_NAME}", Type.Meta, color = Ink.TextFaint, modifier = Modifier.padding(horizontal = 4.dp))
        VGap(24.dp)
    }
}

@Composable
private fun Section(title: String, body: String) {
    CardBox {
        Txt(title, Type.Title)
        VGap(8.dp)
        Txt(body, Type.Soft)
    }
    VGap(12.dp)
}
