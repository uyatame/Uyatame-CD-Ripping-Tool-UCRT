package com.uyatame.ucrt

import com.uyatame.ucrt.data.AppSettings

/** その機能を使うか(使わない機能は、タブ・設定の行・画面の中のボタンから隠す) */
fun AppSettings.featureOn(id: String): Boolean = Features.on(Features.parseOff(featuresOff), id)

/** 下のメニューに出す画面(標準のままなら、使っている機能の画面も出す: AirPlay・Spotify ならストリーミング、アップサンプル・エージング) */
fun AppSettings.navTabsShown(): Set<String> =
    NavTabs.parse(navTabs, airplayEnabled || spotifyEnabled, featureOn(Features.UPSAMPLE), featureOn(Features.AGING))

/** 下のメニューの 1 つの画面を出す・出さないにした設定 */
fun AppSettings.navTabsToggled(id: String, show: Boolean): String =
    NavTabs.toggle(navTabs, id, show, airplayEnabled || spotifyEnabled, featureOn(Features.UPSAMPLE), featureOn(Features.AGING))
