# Android 17 source reference

Source is AOSP frameworks/base, android17-release, revision 94b4c163b7dfe5ce3607f7bb8456f9573f7de57d. Each file was retrieved from the official Gitiles tree and verified against the directory blob ID. See [the original tree](https://android.googlesource.com/platform/frameworks/base/+/94b4c163b7dfe5ce3607f7bb8456f9573f7de57d/).

The files under android17-release are unmodified references. The port in bridge/src/panel uses the AOSP back arrow view, state machine, dimensions and springs. The build packages the Apache 2.0 license and a notice. The separate AndroidX DynamicAnimation 1.1.0 port is stored in bridge/src/springs, using platform API 36 equivalents for the support library utilities. The original sources.jar is available from Google Maven. Its checksum is pinned in tools/port_panel.py.

The unmodified Launcher3 references under Launcher3-android17-release come from
[android17-release, revision c612e6ece389f21c40f8cb9cd9a4b44239f00009](https://android.googlesource.com/platform/packages/apps/Launcher3/+/c612e6ece389f21c40f8cb9cd9a4b44239f00009/).
Each downloaded file was checked against its Gitiles tree entry.

| Module area | Platform behavior used |
| --- | --- |
| EdgeInput and AospEdgeMonitor | SystemUI gesture monitors, exclusion handling, batching and pointer ownership |
| Shell and TargetRouting | WMShell back gesture, remote targets and the PREPARE_BACK_NAVIGATION transition |
| PagePlacement | The optional setting mirrors the destination rectangles of the two standard Shell animations |
| QuickstepProgress | OtherActivityInputConsumer, SwipeUpAnimationLogic and MotionPauseDetector |
| HomeAnimation and HomeSurfaces | LauncherBackAnimationController callbacks, real animation surfaces, blur and shade |
| HomeMotion and LauncherClose | Launcher3 preview geometry, followed by a handoff to the launcher's own close transition. The verified no-source spring is rebased to the current window and centered. |

The launcher transport and HyperOS compatibility code are specific to this
project. The upstream tree is reference material and is excluded from the
Android source sets. No Xiaomi binaries are included in the source tree.
