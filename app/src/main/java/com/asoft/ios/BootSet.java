package com.asoft.ios;

/**
 * What the rootless boot screen is made of for one system: the title, the line for each stage, the picture pack and the
 * layout kind. iOS 27 is the screen as it was (its own pack and its own numbers); macOS, watchOS, iOS 16 and visionOS each have a story
 * of their own (a box pack, {@link BootPack}, over {@link BootLayout}). No Android classes. The pack's frames show only the
 * picture; every word on the screen is here or in {@link RootedBootStage}.
 */
final class BootSet {
    /** The assets of the packs; iOS 27's is {@link BootPack#ASSET}. */
    static final String PACK_MAC = "boot/boot-mac.pack", PACK_WATCH = "boot/boot-watch.pack", PACK_IOS16 = "boot/boot-ios16.pack",
            PACK_VISION = "boot/boot-vision.pack";

    final HostedSystem system;
    final String title;
    final String pack;
    /** macOS: its own stages 8 and 9 are read from the log, and its layout is the notebook's. */
    final boolean mac;
    /** True for a box story (anything but iOS 27). */
    final boolean box;

    private BootSet(HostedSystem system, String title, String pack, boolean mac, boolean box) {
        this.system = system;
        this.title = title;
        this.pack = pack;
        this.mac = mac;
        this.box = box;
    }

    /** The set of {@code s}; iOS 27's for null. */
    static BootSet of(HostedSystem s) {
        if (s == HostedSystem.MACOS) {
            return new BootSet(s, RootedBootFrame.TITLE_MAC, PACK_MAC, true, true);
        }
        if (s == HostedSystem.WATCHOS) {
            return new BootSet(s, "watchOS 27", PACK_WATCH, false, true);
        }
        if (s == HostedSystem.IOS16) {
            return new BootSet(s, "iOS 16", PACK_IOS16, false, true);
        }
        if (s == HostedSystem.VISIONOS) {
            return new BootSet(s, "visionOS 27", PACK_VISION, false, true);
        }
        return new BootSet(HostedSystem.IOS27, BootText.TITLE, BootPack.ASSET, false, false);
    }

    /**
     * The line under the title for a boot stage (0 to {@link RootedBootStage#TOP}). iOS 27 and macOS have theirs in
     * {@link RootedBootStage}. iOS 16 starts the iOS processes (backboardd, SpringBoard: its lock screen) and says them with its
     * own name; watchOS has backboardd too but no SpringBoard, its clock face is Carousel's.
     */
    String caption(int stage) {
        if (!box) {
            return BootText.caption(stage);
        }
        if (stage <= 0) {
            return "Starting " + title;
        }
        if (mac) {
            return RootedBootStage.caption(stage, true);
        }
        if (system.vision()) {
            // backboardd draws it; its home process is SurfBoard, not SpringBoard
            return RootedBootStage.caption(stage, "visionOS", "home view").replace("SpringBoard", "SurfBoard");
        }
        return system.watch() ? RootedBootStage.watchCaption(stage) : RootedBootStage.caption(stage, "iOS 16", "lock screen");
    }

    /**
     * The layout for a frame: watchOS and iOS 16 {@link BootLayout#story}, macOS {@link BootLayout#mac}, visionOS
     * {@link BootLayout#vision}; null for iOS 27.
     */
    BootLayout layout(int width, int height, boolean small, float value, BootPack pack, boolean landscapeGuest) {
        if (!box) {
            return null;
        }
        if (mac) {
            return BootLayout.mac(width, height, small, value, pack == null ? null : pack.box(), pack == null ? null : pack.hole(),
                    landscapeGuest);
        }
        if (system.vision()) {
            return BootLayout.vision(width, height, small, value, pack == null ? null : pack.hole());
        }
        return BootLayout.story(width, height, small, value);
    }
}
