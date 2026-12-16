package com.asoft.ios;

import java.util.List;

/**
 * The sizes of the GPU path's two caches by the phone's RAM (MemTotal, what PhoneMemory.phoneRam reads). Both have a fixed default
 * that is too much on a phone with little memory: drm2kgsl's blob cache in the engine (256 MiB of pinned pages) and the Metal
 * plug-in's persistent shader cache of each guest process (256 MiB: half for the translated shaders, half for the pipeline blobs).
 * A big phone gets nothing from here, so its start is exactly what it was. Pure numbers, so they are unit-tested (RamCapsTest).
 */
final class RamCaps {
    private RamCaps() {}

    /**
     * Below this MemTotal (bytes) a phone is a 6 GB one or smaller. A 6 GB phone reports about 5.6 GB (LowMemoryTest) and an 8 GB one
     * ~7.5 GB, so a 7 GiB (7.5 GB) line would put some 8 GB phones into the small class: the line is decimal, between the two.
     */
    static final long SMALL_PHONE = 6_500_000_000L;

    /** An 8 GB phone is below LowMemory.BIG_PHONE (10 GB, where the app already tells the phones with 12 GB and more apart). */
    static final long MID_PHONE = LowMemory.BIG_PHONE;

    /** drm2kgsl's variable (0010-blob-cache.patch): MiB of pages its kept objects may pin; the engine's default is 256, and 0 means no limit. */
    static final String BLOB_CACHE_ENV = "DRM2KGSL_BLOB_CACHE_MB";

    /** The guest boot word of the Metal plug-in's cache cap (rt add-on; MiB, 16..4096, default 256; an older plug-in ignores it). */
    static final String SHADER_CAP_WORD = "asoft-shcache-cap";

    /**
     * The blob cache size in MiB for a phone of @memTotal bytes: 64 up to a 6 GB phone, 128 up to 10 GB; below 1 (-1) when nothing
     * is passed (a bigger phone, or a MemTotal that could not be read). Never 0: drm2kgsl takes 0 as "no limit".
     */
    static int blobCacheMb(long memTotal) {
        return tier(memTotal);
    }

    /** The shader cache cap in MiB (the same tiers as the blob cache), -1 for none. */
    static int shaderCapMib(long memTotal) {
        return tier(memTotal);
    }

    private static int tier(long memTotal) {
        if (memTotal <= 0) {
            return -1;
        }
        if (memTotal < SMALL_PHONE) {
            return 64;
        }
        return memTotal < MID_PHONE ? 128 : -1;
    }

    /**
     * The guest boot word "asoft-shcache-cap=N" for @memTotal, "" when none is given: a big phone, or @devArgs (dev-args.txt of a dev
     * build) already carry that word, which is the user's choice and replaces ours (a dev-args boot-args-add replaces iOS 27's and
     * macOS's whole list; for iOS 16 and watchOS, which join them, it would give two words).
     */
    static String shaderWord(long memTotal, List<String> devArgs) {
        int mib = shaderCapMib(memTotal);
        if (mib < 0) {
            return "";
        }
        if (devArgs != null) {
            for (String a : devArgs) {
                if (a.contains(SHADER_CAP_WORD + "=")) {
                    return "";
                }
            }
        }
        return SHADER_CAP_WORD + "=" + mib;
    }
}
