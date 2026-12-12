# How it works

## How the setup builds them

Set up builds each system on the phone from Apple's files, the way the Windows installers do. The
downloader fetches only the parts of Apple's IPSW a disk is made of, straight from Apple's servers;
it goes on after an app kill, a restart or a lost network, can wait for Wi-Fi, and has Pause and
Cancel on its notification. Then a small arm64 Linux that comes with the app (the Windows installer's
helper VM) runs in the app's QEMU and builds the disk with the installers' own steps.

- **iOS 16**: 5.8 GB of iOS 16.7.16 (iPhone X). The disk is started once until its lock screen and
  saved, so your first start takes seconds.
- **iOS 26 and watchOS**: the GPU check first, then their shared part once (cloudOS 26.4's kernel,
  firmware and GPU driver, about 1 GB), then about 10.2 GB for iOS 26 or 5 GB for watchOS. iOS 26 is
  started once until it has made its wallpaper, watchOS until its watch face. Besides Apple's servers
  they fetch, from GitHub: a small iOS sysroot ([jprx/darwin-vm](https://github.com/jprx/darwin-vm)),
  our device-tree fix-up (qemu-sptm), the GPU compiler plugin (vphone-cli's GraphicLoader with our
  patch) and the FCS key list [blacktop/ipsw](https://github.com/blacktop/ipsw) carries, used when
  Apple's key service does not answer.
- **iOS 27**: 11.4 GB of iOS 27.0.1 (iPhone18,2), and no first boot. The helper VM makes the first
  content of iOS's data volume and the kernel, from Apple's kernelcache and a kernel kit. That kit and
  a second one (OneiOS's hook scripts and the iOS programs built from its tree) come from this
  repository's releases, about 40 and 37 MB, each file checked against the SHA-256 the app pins. The
  boot add-on (the GPU plug-in and the App Store's signing service, 14 MB, from the same releases,
  checked the same way) comes later: a start without root fetches it, and so does the rooted page's
  Set up; when it cannot be had, iOS 27 starts with the plug-in its data came with and without the
  App Store. After an app update that brings a newer kernel, the card says **Update
  needed** and remakes only the kernel (about a minute, with a 40 MB download); iOS's data is not
  touched.

The app and this repository hold no Apple file: what is built comes from Apple's servers on the phone.

## How the systems run

QEMU runs as the app's child process. A locked phone gives an app no hypervisor, so QEMU emulates
XNU's kernel, but the iOS processes themselves run on the phone's CPU: the native EL0 engine maps
each iOS address space into a helper process and runs its arm64 code there, trapping to QEMU for
system calls and page faults. It needs cores with LSE atomics, RDM, dot product, FP16, RCpc and
DC CVAP; without them QEMU emulates everything. Speed is mostly the big cores. iOS 16's screen is
read straight from the guest's RAM into a GLES texture each display frame. iOS 26 and watchOS draw
through the phone's Vulkan driver (Turnip on an Adreno); without sparse binds from host memory the
GPU runs in the compatibility mode. Input goes over QMP.

iOS 27 takes another road, with no QEMU and no emulated CPU. [OneiOS](https://github.com/akshaynexus/OneiOS)'s
engine, xnuhost, runs Apple's XNU kernel (XNU 12377 from Apple's open source, built with
[UniXNU](https://github.com/UniXNU/UniXNU)'s, OneiOS's and our changes) as a program on Android's own
Linux kernel, the way User-Mode Linux runs Linux. Every iOS task is a process of the app that runs
its arm64 code directly, and iOS draws on the Adreno GPU through a Metal driver made for it, which
runs inside iOS ([CREDITS.md](../CREDITS.md) names its parts). Without root all of that stays inside
the app's own sandbox, which is why Android's limit on an app's child processes matters. With root
the same engine gets the phone's display, touch, sound and modem themselves, and Android's
framework has to stop for as long as iOS has them.
