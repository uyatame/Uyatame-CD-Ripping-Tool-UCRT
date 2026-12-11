package com.uyatame.ucrt

import com.uyatame.ucrt.data.AppSettings

/** その機能を使うか(使わない機能は、タブ・設定の行・画面の中のボタンから隠す) */
fun AppSettings.featureOn(id: String): Boolean = Features.on(Features.parseOff(featuresOff), id)
