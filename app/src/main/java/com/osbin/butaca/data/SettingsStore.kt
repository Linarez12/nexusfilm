package com.osbin.butaca.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accentArgb: Long = 0xFFE50914,
    val useSystemAccent: Boolean = false,
    val amoled: Boolean = false,
    val playerSkipSeconds: Int = 10,
    val playerAutoRotate: Boolean = true,
    // ---- Reproducción
    /** Pasar solo al siguiente capítulo al terminar */
    val autoplayNext: Boolean = true,
    /** Segundos de cuenta regresiva antes del siguiente capítulo */
    val autoplayCountdown: Int = 8,
    /** Preguntar "¿Seguís viendo?" después de N capítulos seguidos sin tocar nada (0 = nunca) */
    val stillWatchingAfter: Int = 3,
    /** Velocidad con la que empieza todo video */
    val defaultSpeed: Float = 1f,
    /** Retroceder unos segundos al reanudar después de una pausa larga (0 = no) */
    val rewindOnResume: Int = 0,
    /** Pasar a ventana flotante (PiP) al salir de la app mientras se reproduce */
    val autoPip: Boolean = true,
    /** Con datos móviles limitar el video a 480p */
    val dataSaver: Boolean = false,
    // ---- Subtítulos
    /** 0 pequeño · 1 normal · 2 grande · 3 muy grande */
    val subSize: Int = 1,
    /** 0 blanco · 1 amarillo · 2 celeste · 3 verde */
    val subColor: Int = 0,
    /** 0 contorno · 1 fondo suave · 2 fondo negro */
    val subBg: Int = 0,
)

private val Context.settingsStore by preferencesDataStore(name = "butaca_settings")

class SettingsStore(private val context: Context) {
    private val kMode = stringPreferencesKey("theme_mode")
    private val kAccent = longPreferencesKey("accent")
    private val kSysAccent = booleanPreferencesKey("system_accent")
    private val kAmoled = booleanPreferencesKey("amoled")
    private val kSkip = longPreferencesKey("player_skip")
    private val kRotate = booleanPreferencesKey("player_rotate")
    private val kAutoNext = booleanPreferencesKey("autoplay_next")
    private val kCountdown = intPreferencesKey("autoplay_countdown")
    private val kStillWatching = intPreferencesKey("still_watching_after")
    private val kSpeed = floatPreferencesKey("default_speed")
    private val kRewind = intPreferencesKey("rewind_on_resume")
    private val kPip = booleanPreferencesKey("auto_pip")
    private val kSaver = booleanPreferencesKey("data_saver")
    private val kSubSize = intPreferencesKey("sub_size")
    private val kSubColor = intPreferencesKey("sub_color")
    private val kSubBg = intPreferencesKey("sub_bg")

    val settings: Flow<AppSettings> = context.settingsStore.data.map { p ->
        AppSettings(
            themeMode = runCatching { ThemeMode.valueOf(p[kMode] ?: "SYSTEM") }.getOrDefault(ThemeMode.SYSTEM),
            accentArgb = p[kAccent] ?: 0xFFE50914,
            useSystemAccent = p[kSysAccent] ?: false,
            amoled = p[kAmoled] ?: false,
            playerSkipSeconds = (p[kSkip] ?: 10L).toInt(),
            playerAutoRotate = p[kRotate] ?: true,
            autoplayNext = p[kAutoNext] ?: true,
            autoplayCountdown = p[kCountdown] ?: 8,
            stillWatchingAfter = p[kStillWatching] ?: 3,
            defaultSpeed = p[kSpeed] ?: 1f,
            rewindOnResume = p[kRewind] ?: 0,
            autoPip = p[kPip] ?: true,
            dataSaver = p[kSaver] ?: false,
            subSize = (p[kSubSize] ?: 1).coerceIn(0, 3),
            subColor = (p[kSubColor] ?: 0).coerceIn(0, 3),
            subBg = (p[kSubBg] ?: 0).coerceIn(0, 2),
        )
    }

    suspend fun setMode(m: ThemeMode) = context.settingsStore.edit { it[kMode] = m.name }
    suspend fun setAccent(argb: Long) = context.settingsStore.edit { it[kAccent] = argb and 0xFFFFFFFFL; it[kSysAccent] = false }
    suspend fun setSystemAccent(on: Boolean) = context.settingsStore.edit { it[kSysAccent] = on }
    suspend fun setAmoled(on: Boolean) = context.settingsStore.edit { it[kAmoled] = on }
    suspend fun setSkip(sec: Int) = context.settingsStore.edit { it[kSkip] = sec.toLong() }
    suspend fun setAutoRotate(on: Boolean) = context.settingsStore.edit { it[kRotate] = on }
    suspend fun setAutoplayNext(on: Boolean) = context.settingsStore.edit { it[kAutoNext] = on }
    suspend fun setAutoplayCountdown(sec: Int) = context.settingsStore.edit { it[kCountdown] = sec }
    suspend fun setStillWatchingAfter(n: Int) = context.settingsStore.edit { it[kStillWatching] = n }
    suspend fun setDefaultSpeed(v: Float) = context.settingsStore.edit { it[kSpeed] = v }
    suspend fun setRewindOnResume(sec: Int) = context.settingsStore.edit { it[kRewind] = sec }
    suspend fun setAutoPip(on: Boolean) = context.settingsStore.edit { it[kPip] = on }
    suspend fun setDataSaver(on: Boolean) = context.settingsStore.edit { it[kSaver] = on }
    suspend fun setSubSize(v: Int) = context.settingsStore.edit { it[kSubSize] = v }
    suspend fun setSubColor(v: Int) = context.settingsStore.edit { it[kSubColor] = v }
    suspend fun setSubBg(v: Int) = context.settingsStore.edit { it[kSubBg] = v }
}
