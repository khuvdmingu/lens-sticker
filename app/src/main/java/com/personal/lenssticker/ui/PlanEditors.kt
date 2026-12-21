package com.personal.lenssticker.ui

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.personal.lenssticker.R
import com.personal.lenssticker.data.Plan
import com.personal.lenssticker.data.Span
import java.time.DayOfWeek

/** 월에서 금까지 고르기. 마지막 하나는 뺄 수 없다 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DayChips(days: Set<DayOfWeek>, onChange: (Set<DayOfWeek>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Plan.WORKDAYS.forEach { d ->
            val on = d in days
            Chip(Plan.dayShort(d), on) {
                val next = if (on) days - d else days + d
                if (next.isNotEmpty()) onChange(next)
            }
        }
    }
}

/** 시간대 여러 개 고치기. 시간을 누르면 시계가 뜨고 1분 단위로 고른다. 마지막 하나는 뺄 수 없다 */
@Composable
fun SpanEditor(spans: List<Span>, onChange: (List<Span>) -> Unit) {
    val ctx = LocalContext.current
    var msg by remember { mutableStateOf("") }
    fun put(i: Int, x: Span) {
        msg = ""
        onChange(spans.toMutableList().also { it[i] = x }.sortedBy { it.from })
    }
    spans.forEachIndexed { i, sp ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip(Plan.clockShort(sp.from), false) {
                pickTime(ctx, sp.from) { m ->
                    // 시작을 끝보다 뒤로 옮기면 끝도 한 시간 뒤로 같이 옮긴다
                    put(i, Span(m, if (m < sp.to) sp.to else minOf(m + 60, 1440)))
                }
            }
            HGap(8.dp)
            Txt("에서", Type.Soft)
            HGap(8.dp)
            Chip(Plan.clockShort(sp.to), false) {
                pickTime(ctx, sp.to) { m ->
                    val to = if (m == 0) 1440 else m
                    if (to > sp.from) put(i, Span(sp.from, to)) else msg = "끝나는 시간은 시작보다 늦어야 해요. 밤 12시를 넘기려면 시간대를 둘로 나눠 주세요."
                }
            }
            if (spans.size > 1) {
                Spacer(Modifier.weight(1f))
                LinkButton("빼기", color = Ink.TextSoft) {
                    msg = ""
                    onChange(spans.filterIndexed { n, _ -> n != i })
                }
            }
        }
    }
    if (msg.isNotEmpty()) {
        VGap(4.dp)
        Txt(msg, Type.Meta, color = Ink.Warn)
    }
    if (Plan.merge(spans).size < spans.size) {
        VGap(4.dp)
        Txt("겹치거나 바로 이어지는 시간대는 하나로 봐요.", Type.Meta)
    }
    Plan.suggest(spans)?.let { more ->
        LinkButton("＋ 시간대 더하기") {
            msg = ""
            onChange((spans + more).sortedBy { it.from })
        }
    }
}

/** 시스템 시계 창. 밤 12시(1440)는 0시로 연다 */
private fun pickTime(ctx: Context, min: Int, onPick: (Int) -> Unit) {
    val m = min % 1440
    TimePickerDialog(ctx, R.style.TimePicker_LensSticker, { _, h, mi -> onPick(h * 60 + mi) }, m / 60, m % 60, false).show()
}
