package com.karrar.shor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/** إعدادات التأثيرات (تسجيل/تشغيل) */
class Fx {
    var speed by mutableFloatStateOf(1f)   // السرعة
    var pitch by mutableFloatStateOf(1f)   // طبقة/تردد الصوت
    var gain by mutableFloatStateOf(0f)    // التضخيم dB
    var bass by mutableFloatStateOf(0f)    // باس dB
    var treble by mutableFloatStateOf(0f)  // حدّة dB
    var loops by mutableIntStateOf(1)      // التكرار (0 = بلا نهاية)
}
