# Which phones, how much space

The README's short answer is on the first page. This is the long one.

Real iOS in an Android app. iOS 16 runs on most 64-bit phones; iOS 26 and watchOS run on phones whose
GPU passes the app's check, which today means most Snapdragon phones (Adreno). A normal phone is
enough: no root, no unlocked bootloader, no Termux and no PC. The app downloads iOS from Apple's own

It is a research preview: iOS 16, iOS 26 and watchOS are slow next to a real iPhone, a setup takes
hours, and some phones hit problems that are not solved yet (listed in [troubleshooting](troubleshooting.md)). The app and this
repository contain no Apple files.

## Will it run on my phone?

| | What the phone needs | Free space while it installs | Space it keeps |
|---|---|---|---|
| **iOS 16** | 64-bit Android 10 or newer. No GPU needed. 6 GB of RAM or more is comfortable; 4 GB phones run it, slowly. | about 26.5 GB | about 6.5 GB, and about 4 GB for its save |
| **iOS 26** | the same, plus a GPU that passes the app's GPU check, and 7 GB of RAM or more (12 GB is comfortable) | about 48 GB | about 12 GB |
| **watchOS** | the same GPU check as iOS 26, and 5 GB of RAM or more | about 20 GB | about 4 GB |
| **iOS 27** (native, experimental) | a Snapdragon phone: an Adreno GPU on Linux kernel 5.10 or newer, and 12 GB of RAM is what it was run with. A phone with less starts with a note and 3 GB for iOS instead of 4; that was not tried. Android's limit on child processes has to be lifted; the app shows how. With root: a phone that has a port. | about 25 GB | about 18 GB, and iOS's own data (about 2 GB at first) |

- The GPU check runs before anything is downloaded and takes about 10 seconds. It says plainly whether
  iOS 26 and watchOS will run on your phone, will never run on it, or are not supported on it yet.
  iOS 27's card on the home screen says what a phone lacks for it.
- Adreno GPUs (Snapdragon) run through the Turnip driver that comes with the app. Some of them (for
  example the Adreno 750 and the 6xx series) run in a compatibility mode that can stop after long use;
  the app saves before that when it can. Mali (most Exynos, MediaTek and Tensor phones), Xclipse and
  PowerVR GPUs do not run iOS 26 or watchOS yet. iOS 16 runs on them, because it draws on the CPU.
- Newer CPUs are much faster. iOS's code runs natively only on cores with a few ARMv8.2 features
  ([How it works](how-it-works.md)), which most phones from 2019 on have; on older cores (Cortex-A73,
  A53) everything is emulated and several times slower.
- [DEVICES.md](../DEVICES.md) lists the phones people have run it on, with the speed they saw. After iOS
  has run for ten minutes on a phone that is not on the list, the app offers to add it.
