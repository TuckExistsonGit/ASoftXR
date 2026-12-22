package com.asoft.ios;

import java.io.File;

/**
 * The guest boot words that belong to one kernel kit (setup/hosted27.json and the other systems' plans, kernelKit.bootWords).
 * The kernel patch that reads them is only in that kit, so they are given exactly when the set's kernel is the kit's result.
 * iOS 27's belong to one Metal add-on too, which needs some of them: the add-on in the set must be the one they were made for.
 * macOS's, watchOS's and iOS 16's are the 16 KiB pages alone and look at the kernel only. A set made with an older kit gets
 * none until it is updated; so does a set with a kernel the user brought.
 * No Android classes: HostedBootWordsTest runs it on a PC JVM.
 */
final class HostedBootWords {
    private HostedBootWords() {}

    /** The marker of the line in the rooted runtime.json that asoft_session.sh reads (one line, the keys in this order). */
    static final String JSON_KEY = "boot_words";
    /** The same for macOS's set: the kernel and the words, no add-on. */
    static final String JSON_KEY_MAC = "boot_words_mac";

    /**
     * The kit's word for 16 KiB VM pages, with its "=" (the plan gives the value). It goes with the cache file (HostedCacheFile,
     * not for macOS) and the user's switch turns both off (HostedPrefs.fastMemory).
     */
    static final String VM_16K = "asoft-vm-16k=";

    /** Whether @words turn the 16 KiB pages on. */
    static boolean hasVm16k(String words) {
        return words != null && (" " + words + " ").contains(" " + VM_16K + "1 ");
    }

    /** @words without the 16 KiB pages' word (the switch is off), the rest in their order; "" for null. */
    static String withoutVm16k(String words) {
        StringBuilder b = new StringBuilder();
        for (String w : (words == null ? "" : words.trim()).split(" ")) {
            if (!w.isEmpty() && !w.startsWith(VM_16K)) {
                b.append(b.length() == 0 ? "" : " ").append(w);
            }
        }
        return b.toString();
    }

    /**
     * The words for a start: @setKernelSha256 is the kernel the set's manifest.json records, @addonSha256 the add-on beside it
     * (null: none, or not the pinned bytes). "" when the plan has no words for this pair.
     */
    static String words(HostedSetupPlan plan, String setKernelSha256, String addonSha256) {
        if (plan == null || plan.kernelKit == null || plan.kernelKit.bootWords == null || setKernelSha256 == null) {
            return "";
        }
        HostedSetupPlan.KernelKit k = plan.kernelKit;
        if (!k.kernel.sha256.equalsIgnoreCase(setKernelSha256)
                || k.bootWords.gpuAddon != null && !k.bootWords.gpuAddon.equalsIgnoreCase(addonSha256)) {
            return "";
        }
        return k.bootWords.words;
    }

    /**
     * The words of the set in @imageDir: its manifest's kernel, and for words that belong to an add-on (iOS 27's) the add-on file
     * there when it is the pinned one (@addon: runtime.json's gpu_addon, which HostedAddon.state compares byte for byte; not
     * looked at for another system). "" when not.
     */
    static String forSet(HostedSetupPlan plan, File imageDir, HostedAddon.Pins addon) {
        if (plan != null && plan.kernelKit != null && plan.kernelKit.bootWords != null && plan.kernelKit.bootWords.gpuAddon == null) {
            HostedCurrency.SetFacts set = HostedCurrency.read(imageDir);
            return words(plan, set.kernel == null ? null : set.kernel.sha256, null);
        }
        if (plan == null || addon == null || addon.problem != null || HostedAddon.state(imageDir, addon) != HostedAddon.State.CURRENT) {
            return "";
        }
        HostedCurrency.SetFacts set = HostedCurrency.read(imageDir);
        return words(plan, set.kernel == null ? null : set.kernel.sha256, addon.sha256);
    }

    /**
     * What the rooted runtime.json carries for the session script: the line {@code "boot_words": {"kernel": K, "gpu_addon": A,
     * "words": W}}, one line, or null when the plan has no words or the add-on the runtime pins is not the one they are for. The
     * script gives W only when the image set's own list says its kernel.kc is K and its kernel.kc.gpuaddon is A.
     */
    static String runtimeLine(HostedSetupPlan plan, String pinnedAddonSha256) {
        if (plan == null || !plan.system.ios27() || plan.kernelKit == null || plan.kernelKit.bootWords == null || pinnedAddonSha256 == null
                || !plan.kernelKit.bootWords.gpuAddon.equalsIgnoreCase(pinnedAddonSha256)) {
            return null;
        }
        HostedSetupPlan.KernelKit k = plan.kernelKit;
        return "  \"" + JSON_KEY + "\": {\"kernel\": \"" + k.kernel.sha256 + "\", \"gpu_addon\": \"" + k.bootWords.gpuAddon
                + "\", \"words\": \"" + k.bootWords.words + "\"}";
    }

    /**
     * macOS's line beside it: {@code "boot_words_mac": {"kernel": K, "words": W}}, or null when @plan (setup/hostedmac.json) has no
     * words. The script gives W to macOS's set only when that set's own list says its kernel.kc is K.
     */
    static String macRuntimeLine(HostedSetupPlan plan) {
        if (plan == null || !plan.system.mac() || plan.kernelKit == null || plan.kernelKit.bootWords == null) {
            return null;
        }
        return "  \"" + JSON_KEY_MAC + "\": {\"kernel\": \"" + plan.kernelKit.kernel.sha256 + "\", \"words\": \""
                + plan.kernelKit.bootWords.words + "\"}";
    }
}
