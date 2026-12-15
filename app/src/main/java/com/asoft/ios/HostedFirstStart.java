package com.asoft.ios;

/** The first-start note of a guest card: the first Metal start prepares the phone GPU's shaders, which keeps the screen black for a while. */
final class HostedFirstStart {
    private HostedFirstStart() {
    }

    /** Shown while Metal will be used and no Metal start has made the shader cache yet; gone after the first one that reached its first picture. */
    static boolean show(boolean metalWillBeUsed, boolean cacheMade) {
        return metalWillBeUsed && !cacheMade;
    }

    /** The string for the card: watchOS says "about 5 minutes", iOS 16 "a few minutes"; 0 for the other systems or when it is not shown. */
    static int text(HostedSystem s, boolean metalWillBeUsed, boolean cacheMade) {
        if (!show(metalWillBeUsed, cacheMade)) {
            return 0;
        }
        return s.watch() ? R.string.first_start_shaders_watch : s.ios16() ? R.string.first_start_shaders_ios16 : 0;
    }
}
