# Third-party notices

PodPlayer is MIT licensed (see LICENSE). It is built with these open-source libraries,
all distributed under the **Apache License 2.0** (https://www.apache.org/licenses/LICENSE-2.0):

| Library | Used for | Project |
|---|---|---|
| Kotlin + kotlinx.coroutines | language, async work | https://kotlinlang.org , https://github.com/Kotlin/kotlinx.coroutines |
| Jetpack Compose (UI, Foundation, Animation, Material 3) | all of the interface | https://developer.android.com/jetpack/compose |
| AndroidX Activity | activity + Compose entry point, permissions | https://developer.android.com/jetpack/androidx/releases/activity |
| AndroidX Lifecycle | ViewModel | https://developer.android.com/jetpack/androidx/releases/lifecycle |
| AndroidX Core | compatibility helpers | https://developer.android.com/jetpack/androidx/releases/core |
| AndroidX Media3 (ExoPlayer, Session) | audio playback, media notification | https://github.com/androidx/media |
| Google Guava | collections / futures used by Media3 | https://github.com/google/guava |

The click and tick sounds in `app/src/main/res/raw` are original samples generated for this project.
"iPod" is a trademark of Apple Inc.; PodPlayer is an unaffiliated fan project.
