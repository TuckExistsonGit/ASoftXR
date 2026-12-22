package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** What the rooted page does after the root manager's answer: a check follows a grant by itself, once, and nothing else. */
public class RootedJobStateTest {
    private static final RootedGrant.Reading ALLOWED = new RootedGrant.Reading(RootedGrant.Answer.ALLOWED, 0, "u:r:magisk:s0", "uid=0(root)");

    private static RootedJob.State asked(RootedGrant.Reading g) {
        RootedJob.State s = new RootedJob.State().begun(RootedJob.Phase.GRANTING, "Waiting").answered(g);
        assertTrue(s.busy());
        assertFalse("not while the grant's job runs", s.readNext());
        return g.isRoot() ? s.ended(g.line(), null) : s.ended(null, g.line());
    }

    @Test
    public void rootAllowedOnThePageIsFollowedByACheck() {
        RootedJob.State s = asked(ALLOWED);
        // the state the page was stuck in: a line, no failure, nothing read
        assertEquals(ALLOWED.line(), s.message);
        assertFalse(s.failed);
        assertNull(s.status);
        assertTrue(s.readNext());
        assertTrue("a copy keeps it", s.copy().readNext());
    }

    @Test
    public void everyOtherAnswerWaitsForThePerson() {
        for (RootedGrant.Answer a : RootedGrant.Answer.values()) {
            if (a != RootedGrant.Answer.ALLOWED) {
                RootedJob.State s = asked(new RootedGrant.Reading(a, -1, "", ""));
                assertTrue(a.name(), s.failed);
                assertFalse(a.name(), s.readNext());
            }
        }
    }

    @Test
    public void aCheckThatFailsIsNotRepeatedByItself() {
        RootedJob.State s = asked(ALLOWED).begun(RootedJob.Phase.CHECKING, "Asking");
        assertFalse(s.readNext());
        s = s.ended(null, "The root script did not answer.");
        assertTrue(s.failed);
        assertNull(s.status);
        assertFalse(s.readNext());
        // "Ask again" on that page: allowed again, so read again
        s = s.begun(RootedJob.Phase.GRANTING, "Waiting").answered(ALLOWED).ended(ALLOWED.line(), null);
        assertTrue(s.readNext());
    }

    @Test
    public void anotherJobAfterTheGrantEndsIt() {
        RootedJob.State s = asked(ALLOWED).begun(RootedJob.Phase.SETTING_UP, "Removing").ended("Removed.", null);
        assertFalse(s.readNext());
        assertFalse("nothing was asked yet", new RootedJob.State().readNext());
    }
}
