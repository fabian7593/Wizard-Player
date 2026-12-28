[![Banner de Wizard Player](https://github.com/fabian7593/Wizard-Player/blob/main/imgs/fulllogo.png)](https://github.com/fabian7593/Wizard-Player)

# WIZARD PLAYER ⚡

[Read it in English](https://github.com/fabian7593/Wizard-Player/blob/main/README.md)

[![](https://jitpack.io/v/fabian7593/Wizard-Player.svg)](https://jitpack.io/#fabian7593/Wizard-Player)

📌 **Importante:**
Esta es la documentación oficial de **Wizard Player**, una librería profesional y funcional para reproducir video en Android TV, teléfonos y tablets.
Aunque está escrita con un tono sarcástico y humorístico para hacerla más entretenida, todo el contenido es completamente válido, útil y listo para producción.

🌐 **Míralo antes de instalarlo:** [**fabian7593.github.io/Wizard-Player**](https://fabian7593.github.io/Wizard-Player/es/)
Cambia un ajuste, mira la captura real y llévate la línea de código. También hay un [video de 9 minutos](https://youtu.be/wUU6l5rL3GI) donde Wizard Skull explica todo lo que trae ([también en inglés](https://youtu.be/PEVWQtA4hkM)).

🤝 **Ya ronda en producción:** Wizard Player es el reproductor de nuestro partner [**Vortex**](https://www.vortexvip.org/es), con más de 200 usuarios viéndolo en producción.

🧙 **Quién invocó todo esto:** Arcane Coder (Fabián Rosales). [CV](https://fabian7593.github.io/) · [LinkedIn](https://www.linkedin.com/in/frosales-softdev/) · [GitHub](https://github.com/fabian7593)

**En la TV, solo con el control remoto.** La app de ejemplo y el reproductor, con el foco siempre a la vista: subtítulos amarillos, otro idioma, otro tamaño de imagen y de vuelta al principio.

![La app de ejemplo y el reproductor en Android TV, manejados con el control remoto](https://github.com/fabian7593/Wizard-Player/blob/main/imgs/tv-es.gif?raw=true)

| En la TV | La app de ejemplo |
|---|---|
| ![El reproductor en Android TV, con el panel de audio y subtítulos](https://github.com/fabian7593/Wizard-Player/blob/main/imgs/player-es.jpg?raw=true) | ![La app de ejemplo, con los ajustes de subtítulos](https://github.com/fabian7593/Wizard-Player/blob/main/imgs/settings-es.jpg?raw=true) |

## 💀 WIZARD SKULL 🧟‍♀️

<img src="https://github.com/fabian7593/Wizard-Player/blob/main/imgs/icononly.png?raw=true" alt="WIZARDSKULL" width="120"/>

> *"Ah... sabía que invocarías mi nombre. Soy Wizard Skull, la voluntad resucitada de Arcane Coder, volví a la vida tras el legendario Ayuno del Programador. Tres días sin dormir, sin comer, sin beber, sin fumar y sin ducharse (por supuesto xD), solo escupiendo Kotlin como un degenerado. El resultado: Wizard Player. Ahora inclínate, aprendiz, y contempla el reproductor VLC más espectral de la historia de Android."*

---

## 🔎 Menú de Invocaciones

* [¿Qué es Wizard Player?](#qué-es-wizard-player)
* [Funciones Hechizantes](#funciones-hechizantes)
* [Cómo Instalar (Invoca el Artefacto)](#cómo-instalar-invoca-el-artefacto)
* [Cómo Usarlo (sin vender tu alma)](#cómo-usarlo-sin-vender-tu-alma)
* [Todos los Ajustes (`PlayerConfig`)](#todos-los-ajustes-playerconfig)
* [Todos los Textos (`PlayerLabels`)](#todos-los-textos-playerlabels)
* [Eventos y Seguimiento](#eventos-y-seguimiento)
* [Ventana Flotante (picture-in-picture)](#ventana-flotante-picture-in-picture)
* [Cast](#cast)
* [La App de Ejemplo](#la-app-de-ejemplo)
* [Si vienes de la 0.1.x](#si-vienes-de-la-01x)
* [Compatibilidad Infernal](#compatibilidad-infernal)
* [Contribuir al Caos](#contribuir-al-caos)
* [Despedida desde el Más Allá](#despedida-desde-el-más-allá)

---

## ¿Qué es Wizard Player?

Wizard Player es una **biblioteca open-source para Android**, creada por el mítico [Arcane Coder](https://github.com/fabian7593) durante una sesión de programación tan intensa que casi atraviesa el plano existencial.

Es una sola función de Jetpack Compose, `WizardVideoPlayer`, con todo lo que un reproductor necesita alrededor del motor de VLC: controles para dedos y para control remoto, idiomas, subtítulos, tamaño de la imagen, lista de videos, continuar viendo y paciencia para las malas conexiones. Reproduce videos como un mago gris en Android TV, teléfonos, tablets... y según los rumores, hasta en una cafetera inteligente.

Abre lo que abre VLC: MP4, MKV, AVI, HLS, RTSP y compañía, con los audios y subtítulos que traigan. Todo lo necesario para que sientas que tienes tu propio canal de televisión... legal, claro *guiño guiño*.

---

## Funciones Hechizantes

* **VLC por dentro** (LibVLC 3.7.2): los formatos que otros reproductores se niegan a abrir.
* **Hecho para el control remoto**: controles, paneles laterales y enfoque pensados para Android TV.
* **Hecho para los dedos**: botones −10 / +10, doble toque para adelantar que suma con cada toque, y flecha para volver.
* **Audio, subtítulos e imagen** en paneles laterales, sin detener el video. Reconoce los idiomas por nombre o por código, y no confunde el español latino con el de España.
* **Recuerda el idioma**: lo que el espectador elige queda para los siguientes episodios.
* **Continuar viendo**: abre justo en el segundo guardado y ofrece empezar de nuevo.
* **Lista de videos y autoplay**: el siguiente empieza solo.
* **Sobrevive a las malas redes**: vuelve a abrir el video donde iba tras un corte, un congelamiento o una pausa larga, y te puede pedir otra dirección.
* **Subtítulos a tu gusto**: tamaño, contorno, sombra y color.
* **Ventana flotante** (picture-in-picture) y ganchos de **cast** para tu app.
* **Tu marca**: color de acento, color de los paneles y tu logo en la esquina (tu marca NO PIRATA *guiño guiño*).
* **Cualquier idioma**: todos los textos son parámetros.

---

## Cómo Instalar (Invoca el Artefacto)
> *"Ah... el rito de la integración. No es solo código... es un pacto."*

### Paso 1: Habilita JitPack (abre el portal)

En tu **`settings.gradle.kts`**, añade JitPack al bloque de repositorios:

```kotlin
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

### Paso 2: Añade la librería (absorbe la magia)

En el `build.gradle.kts` del módulo donde quieras invocar al reproductor:

```kotlin
dependencies {
    implementation("com.github.fabian7593:Wizard-Player:1.0.0") // 👈 El artefacto sagrado
}
```

Tu módulo necesita Jetpack Compose activado, `minSdk` 24 o más y `compileSdk` 35 o más.

### Paso 3: Que Android no reinicie tu actividad

El reproductor pone el teléfono en horizontal. Declara estos cambios en la actividad que lo muestra, o Android la reiniciará (con el video) en cada giro:

```xml
<activity
    android:name=".PlayerActivity"
    android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboard|keyboardHidden|navigation|uiMode" />
```

**R8 / ProGuard:** nada que hacer. Las reglas viajan dentro de la librería.

**Tamaño:** VLC trae sus propios códecs para cuatro tipos de procesador, así que un APK con todos pesa unos 200 MB. Publica un App Bundle (cada equipo baja solo su parte, unos 50 MB) o deja solo los que necesitas:

```kotlin
android {
    defaultConfig {
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
}
```

---

## Cómo Usarlo (sin vender tu alma)

El hechizo completo. Solo `config` y `onExit` son obligatorios:

```kotlin
class PlayerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WizardVideoPlayer(
                config = PlayerConfig(
                    videoItems = listOf(
                        VideoItem(
                            title = "Big Buck Bunny",
                            url = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
                        )
                    ),
                    isTv = DeviceTypeUtils.isTv(this)
                ),
                onExit = { finish() }
            )
        }
    }
}
```

Y con un poco más de ambición:

```kotlin
WizardVideoPlayer(
    config = PlayerConfig(
        videoItems = listOf(
            VideoItem(
                title = "Episodio 1",
                subtitle = "El comienzo del caos",
                url = "https://tuservidoroscuro.com/ep1.mkv",
                season = 1,
                episodeNumber = 1,
                lastSecondView = 666 // segundos: abre justo ahí
            ),
            VideoItem(
                title = "Episodio 2",
                url = "https://tuservidoroscuro.com/ep2.mkv",
                season = 1,
                episodeNumber = 2
            )
        ),
        isTv = DeviceTypeUtils.isTv(context),
        showUnifiedLanguageButton = true,
        preferenceLanguage = "es-mx",
        preferenceSubtitle = "off",
        accentColor = 0xFFB2D732.toInt(),
        watermarkResId = R.drawable.tu_logo
    ),
    labels = PlayerLabels(
        exitPrompt = "Pulsa atrás otra vez para salir... si te atreves",
        nextEpisodeLabel = "Siguiente maldición"
    ),
    onAudioChanged = { idioma -> preferencias.audio = idioma },
    onSubtitleChanged = { idioma -> preferencias.subtitulos = idioma },
    onGetCurrentTime = { milisegundos -> historial.guardar(milisegundos) },
    onExit = { segundos ->
        historial.guardar(segundos * 1000)
        showPlayer = false
    }
)
```

El reproductor ocupa toda la pantalla: pone el teléfono en horizontal, oculta las barras del sistema y mantiene la pantalla encendida. Si vive en la misma actividad que el resto de tu app, deja todo como estaba al cerrarlo:

```kotlin
FullscreenManager.setupFullscreenMode(
    activity,
    keepScreenOn = false,
    lockLandscape = false,
    showStatusBar = true,
    consumeInsets = false
)
activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
```

---

## Todos los Ajustes (`PlayerConfig`)

> *"Ah, joven mortal curioso... déjame explicarte cada pergamino oscuro del `PlayerConfig`. Si no los defines, se invocan los valores por defecto que puedes ver en el código... o en los susurros del inframundo."*

### Los videos

| Ajuste | Por defecto | Qué hace |
|---|---|---|
| `videoItems` | obligatorio | Tu lista de videos malditos. Cada `VideoItem` lleva `title`, `url` y, si quieres, `subtitle` (segunda línea), `season`, `episodeNumber` y `lastSecondView` (el segundo donde quedó el alma del espectador). |
| `startEpisodeNumber` | `null` | Empieza por el video con ese `episodeNumber`. |
| `autoPlay` | `true` | Empieza solo y pone el siguiente al terminar, como poseído por un demonio multimedia. `false`: espera a que pulsen reproducir, y se cierra al terminar. |
| `playbackProgress` | `180_000` | Cada cuánto, en **milisegundos**, avisan `onGetCurrentTime` y `onGetCurrentItem` mientras se reproduce. |
| `isTv` | `false` | Pasa `DeviceTypeUtils.isTv(context)`: adapta el sonido y los códecs a una TV. Los controles (control remoto o dedos) se eligen solos. |

### Idiomas

| Ajuste | Por defecto | Qué hace |
|---|---|---|
| `preferenceLanguage` | `"en"` | Audio que se elige: `es`, `es-mx` (latino), `es-es` (España), `en`, `fr`, `pt`, `de`, `it`, `ja`, `ko`, `zh`. El élfico sigue en negociaciones. |
| `preferenceSubtitle` | `"es"` | Subtítulos que se eligen, con los mismos códigos. `"off"` o `null`: ninguno. |

### Botones

| Ajuste | Por defecto | Qué hace |
|---|---|---|
| `showAudioButton` / `showSubtitleButton` | `true` | Un botón para cada uno. |
| `showUnifiedLanguageButton` | `false` | Un solo botón de audio y subtítulos en lugar de esos dos. |
| `showAspectRatioButton` | `true` | El botón para cambiar el tamaño de la imagen. Fundamental para los exorcismos visuales. |
| `touchSeekEnabled` | `true` | Doble toque a los lados para adelantar o atrasar (pantallas táctiles). |
| `touchSeekStepSeconds` | `10` | Segundos de cada toque y de los botones −/+. |

### Imagen

| Ajuste | Por defecto | Qué hace |
|---|---|---|
| `preferenceVideoSize` | `AUTOFIT` | `AUTOFIT`, `FILL` (sin barras negras, recorta los bordes), `CINEMATIC` (2:1), `RATIO_16_9`, `RATIO_4_3`, `RATIO_ULTRAWIDE` (21:9). |
| `enableLegacyAspectRatioAutoDetect` | `false` | Estira a 16:9 los videos viejos en 4:3 mientras el tamaño sea `AUTOFIT`. |

### Estilo de los subtítulos

| Ajuste | Por defecto | Qué hace |
|---|---|---|
| `fontSize` | `MEDIUM` | `XSMALL`, `SMALL`, `MEDIUM`, `HIGH`, según el tamaño de tu alma. |
| `borderType` | `BASIC` | Contorno: `NONE`, `BASIC`, `NORMAL`. Elegancia del inframundo. |
| `hasShadowText` | `true` | Sombra. A Wizard Skull le encantan las sombras. |
| `textColor` | `0xffffff` | Color RGB, sin transparencia. |

### Tu marca

| Ajuste | Por defecto | Qué hace |
|---|---|---|
| `accentColor` | `0xFF3399FF` | La barra de progreso y la marca de la opción elegida. Un color claro y saturado se lee mejor sobre el video. |
| `primaryColor` | `0xFF2C7414` | El destello del doble toque. |
| `panelColor` | `0xF2141B24` | Fondo de los paneles laterales. Que sea casi opaco. |
| `watermarkResId` | `null` | Logo en la esquina. Tu canal, o tu cara si te crees influencer. |
| `showWatermark` | `true` | Muestra u oculta ese logo. |
| `brandingSize` | `32` | Su tamaño en dp. |

### Conexión y salir de la app

| Ajuste | Por defecto | Qué hace |
|---|---|---|
| `networkCachingMs` | `7777` | Cuánto video se descarga por adelantado: `7777` (unos 6 s), `11111` (unos 20 s), `15000` (unos 45 s) o `25000` (más de un minuto). |
| `availableMemoryMb` | `null` | Memoria libre del equipo, para que esa descarga nunca use más de un octavo. |
| `reopenAfterPauseMs` | `120_000` | Tras una pausa más larga que esto, el video se vuelve a abrir en el mismo punto, porque es probable que el servidor ya haya colgado. `0`: nunca. |
| `exitOnBackground` | `false` | Al salir de la app, el reproductor se cierra y avisa su posición en lugar de esperar en pausa. Recomendado en TV. |

### Rendimiento y sonido (TVs débiles, esto es para ustedes)

| Ajuste | Por defecto | Qué hace |
|---|---|---|
| `preferHardwareDecoding` | `true` | Usa el chip de video del equipo. `false`: todo lo hace el procesador. `null`: decide el reproductor. |
| `forceHardwareStrict` | `false` | Nunca recurre al procesador. |
| `decodePerformance` | `"quality"` | `"quality"`, `"balanced"` o `"performance"`: menos detalle, menos trabajo. |
| `forceNoDropLateFrames` / `forceNoSkipFrames` | `false` | Dibuja todos los cuadros, aunque lleguen tarde. Solo para equipos potentes. |
| `forceSoftwareAudio` | `false` | Para TVs que se quedan mudas con sonido AC3 / EAC3. |
| `normalizeVolume` | `false` | Empareja los videos muy fuertes y muy bajos. |
| `stereoDownmix` | `false` | De envolvente a estéreo: voces más claras en dos parlantes. |

`focusColor`, `inactiveColor`, `diameterButtonCircleDp`, `iconSizeDp` y `castEnabled` siguen ahí para que tu código compile, pero no hacen nada desde la 1.0.0.

Para callar lo que el reproductor escribe en Logcat: `Config.SHOW_LOGS = false`.

---

## Todos los Textos (`PlayerLabels`)

Los textos vienen en inglés y todos se pueden cambiar. Con `stringResource(...)` el reproductor habla el idioma de tus usuarios:

```kotlin
PlayerLabels(
    audioSubtitlesLabel = stringResource(R.string.player_audio_subtitles),
    pictureLabel = stringResource(R.string.player_picture),
    nextEpisodeLabel = stringResource(R.string.player_next),
    exitPrompt = stringResource(R.string.player_exit_prompt),
    errorConnectionMessage = stringResource(R.string.player_no_connection),
    resumingFromLabel = stringResource(R.string.player_resuming_from), // "Continúa en %1$s"
    startOverLabel = stringResource(R.string.player_start_over)
    // ...
)
```

La lista completa, ya traducida al inglés y al español y lista para robar, está en la app de ejemplo: [`DemoPlayer.kt`](https://github.com/fabian7593/Wizard-Player/blob/main/app/src/main/java/com/wizardskull/example/player/DemoPlayer.kt), [`values/strings.xml`](https://github.com/fabian7593/Wizard-Player/blob/main/app/src/main/res/values/strings.xml) y [`values-es/strings.xml`](https://github.com/fabian7593/Wizard-Player/blob/main/app/src/main/res/values-es/strings.xml).

---

## Eventos y Seguimiento

Wizard Player lanza eventos como hechizos. Todos son opcionales, menos `onExit`:

| Evento | Cuándo avisa | Qué trae |
|---|---|---|
| `onExit` | El reproductor se tiene que cerrar: aquí lo quitas de la pantalla | Posición en **segundos** |
| `onGetCurrentItem` | Empieza un video, y cada `playbackProgress` | El `VideoItem` |
| `onGetCurrentTime` | Cada `playbackProgress`, al cambiar de video y al salir | Posición en **milisegundos** |
| `onDurationKnown` | VLC ya sabe cuánto dura el video | El `VideoItem` y sus segundos |
| `onAudioChanged` / `onSubtitleChanged` | El espectador elige otro idioma | Código del idioma (`"off"`: sin subtítulos) |
| `onAspectRatioChanged` | Se aplica el tamaño de la imagen, también solo | Tamaño |
| `onUserSelectedAspectRatio` | El espectador elige un tamaño: guarda este | Tamaño |
| `onStreamUrlFailed` | Un video no se pudo abrir | Devuelve otra dirección para probar, o `null` |
| `onPlaybackStartTimeout` | Un video no empezó en 20 s | Dirección y detalles |
| `onPlaybackRecovered` | Un corte o congelamiento se arregló solo | De qué se recuperó |
| `onNonFatalError` | Algo falló sin detener el reproductor: para Crashlytics y compañía | Error y detalles |
| `onMediaPlayerReady` | El motor está listo | El `LibVLC` y el `MediaPlayer` de VLC, si necesitas tocar las entrañas |

Cuidado: si tus direcciones llevan usuario o contraseña, no las escribas en ningún registro.

---

## Ventana Flotante (picture-in-picture)

Para teléfonos y tablets con Android 8 o más. La ventana es de Android y de tu actividad; el reproductor esconde sus controles dentro de ella y te entrega un control remoto:

```kotlin
WizardVideoPlayer(
    // ...
    showPictureInPictureButton = true,
    onPictureInPictureClick = { activity.enterPictureInPictureMode(params) },
    isInPictureInPicture = estaEnLaVentana,      // de onPictureInPictureModeChanged
    keepPlayingWhenLeaving = { vaParaLaVentana }, // true: no pauses, se está abriendo la ventana
    onPlayerRemoteReady = { remote -> playerRemote = remote }
)
```

`PlayerRemote` tiene `isPlaying`, `currentPositionSeconds()`, `togglePlayPause()` y `seekBy(seconds)`, para los botones de la ventana. Al cerrarla, llega `onExit` con la posición. La actividad necesita `android:supportsPictureInPicture="true"`.

Una completa, con sus botones −10, pausa y +10, lista para copiar: [`FloatingWindow.kt`](https://github.com/fabian7593/Wizard-Player/blob/main/app/src/main/java/com/wizardskull/example/player/FloatingWindow.kt).

---

## Cast

La librería dibuja el botón y se hace a un lado; enviar el video a la otra pantalla es trabajo de tu app, con el SDK que prefieras:

```kotlin
WizardVideoPlayer(
    // ...
    showCastButton = true,               // en una TV nunca aparece
    onCastButtonClick = { tuCast.elegirEquipo() },
    isPreparingCast = tuCast.conectando, // pausa mientras tanto
    isCasting = tuCast.reproduciendo,
    castOverlayContent = { TuPantallaDeCast() },
    localResumeAfterCast = url to segundos, // dónde seguir después en el teléfono
    keepPlayerAliveWhileCasting = false     // true solo si transmites con este mismo VLC
)
```

---

## La App de Ejemplo

El módulo `app` es un laboratorio del reproductor: prueba todos los ajustes desde la pantalla, con el control remoto o con los dedos, sin escribir código. Agrega tu propio video por su dirección, mira lo que trae cada evento en la sección **Eventos**, y prueba la ventana flotante y el botón de cast.

Abre el proyecto en Android Studio y ejecuta `app`, o:

```bash
./gradlew :app:installDebug
```

Necesita JDK 17 o más. La misma app sirve para TV, teléfono y tablet, en inglés y en español. En teléfonos y tablets también se usa en vertical; solo el reproductor se pone en horizontal, y al salir la pantalla vuelve a como la tenías.

---

## Si vienes de la 0.1.x

La versión 1.0.0 es un reproductor nuevo por dentro, pero tu llamada a `WizardVideoPlayer` debería seguir compilando. Qué revisar:

* `onExit` ahora trae la posición en segundos.
* `playbackProgress` es cada cuánto se avisa la posición. Estaba documentado como el punto para continuar, y nunca lo fue: ese es `VideoItem.lastSecondView`.
* El color de la barra de progreso ahora es `accentColor`. `primaryColor` es solo el destello del doble toque.
* El diálogo de "¿Continuar viendo?" ya no existe: el video abre en el segundo guardado con un aviso corto para empezar de nuevo. Sus textos son `resumingFromLabel` y `startOverLabel`.
* El botón del siguiente video usa `nextEpisodeLabel` en lugar de `nextLabel`.
* La librería ya no pide permiso para leer el almacenamiento. Si reproduces archivos del equipo, decláralo en tu app.
* Los widgets `AdaptiveNextButton`, `ContinueWatchingDialog`, `ScrollableDialogList` y `TvIconButton` ya no existen.

---

## Compatibilidad Infernal

Android 7.0 (API 24) en adelante:

* Android TV y Google TV
* Teléfonos
* Tablets
* Vehículos (no aprobados por el ministerio de transporte, pero wow)

---

## Contribuir al Caos

1. Haz un fork
2. Crea una función
3. Compruébala: `./gradlew :WizardPlayerLibrary:testDebugUnitTest`
4. Abre un PR con tu sangre

¿Encontraste un bug? [Abre un issue](https://github.com/fabian7593/Wizard-Player/issues) con el equipo, la versión de Android y lo que hiciste antes de la maldición.

O contacta directamente con Arcane Coder en [LinkedIn](https://www.linkedin.com/in/frosales-softdev/) o [GitHub](https://github.com/fabian7593)... si es que logra volver del limbo de bugs.
En todo caso, también puedes usar la ouija, nos vemos hoy a medianoche.

**Para publicar una versión** (solo los guardianes del repositorio): cambia `libraryVersion` en `WizardPlayerLibrary/build.gradle.kts`, haz commit y sube un tag con ese mismo número. JitPack la compila la primera vez que alguien la pide. Para probarla antes en tu computadora:

```bash
./gradlew :WizardPlayerLibrary:publishReleasePublicationToMavenLocal
```

---

## Despedida desde el Más Allá

> *"Tras implementar Wizard Player, podrás reproducir todos tus videos con todos los permisos de copyright y leyes vigentes... no como otros que usan XUI ONE o XTREAM UI para contenidos sin derechos... guiño guiño..."*

<img src="https://github.com/fabian7593/Wizard-Player/blob/main/imgs/agatha-wink-cat.gif?raw=true" alt="WIZARDSKULL" width="240"/>

> *"Que tus framerates sean suaves, tus subtítulos estén bien sincronizados, y tus codecs nunca fallen... Wizard Skull se despide, hasta la próxima invocación."*

---

Licencia Apache 2.0 © Arcane Coder

Wizard Player usa [LibVLC](https://www.videolan.org/vlc/libvlc.html), de VideoLAN, con licencia LGPL 2.1 o posterior: si publicas una app con él, cumple también esa licencia.

Los videos de ejemplo son películas abiertas de la Blender Foundation: *Elephants Dream* (la de las capturas), *Sintel* y *Big Buck Bunny*, con licencia Creative Commons Attribution.
