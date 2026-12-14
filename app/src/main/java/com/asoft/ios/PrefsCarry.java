package com.asoft.ios;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What moves from one preference file to another when a setting changes its home (HostedShared, RootedPrefs, HostedPrefs): the
 * decision only, over the files' contents as maps, so a JVM test pins it. The old file is never changed and nothing is deleted
 * from it; an install that has the old keys keeps them, and a build that goes back to reading them still finds them.
 */
final class PrefsCarry {
    private PrefsCarry() {}

    /** The key that marks the one-time carry-over as done, in the new file. */
    static final String DONE = "carried";

    /**
     * What to copy once from @old into @neu: the entries of @keys that @old has and @neu has not. Nothing when @neu already has
     * {@link #DONE}: from then on the new file is the only truth, so a key that was removed from it (the phantom record after an
     * undo) is not brought back from the old file. The caller writes the result with {@link #DONE} in one edit.
     */
    static Map<String, Object> once(Map<String, ?> neu, Map<String, ?> old, Collection<String> keys) {
        Map<String, Object> copy = new LinkedHashMap<>();
        if (neu.containsKey(DONE)) {
            return copy;
        }
        for (String k : keys) {
            if (!neu.containsKey(k) && old.containsKey(k)) {
                copy.put(k, old.get(k));
            }
        }
        return copy;
    }

    /**
     * A setting that each system keeps for itself but that one value served before: what @own's @ownKey should now be set to.
     * Null when @own has it already (nothing to write); else the value @other has under @otherKey, else @dflt, which is what
     * reading it gave while it was one setting. Writing it at the first read is what makes the two independent from then on: a
     * later change of the other's value does not move this one.
     */
    static Object inherit(Map<String, ?> own, String ownKey, Map<String, ?> other, String otherKey, Object dflt) {
        if (own.containsKey(ownKey)) {
            return null;
        }
        return other.containsKey(otherKey) ? other.get(otherKey) : dflt;
    }
}
