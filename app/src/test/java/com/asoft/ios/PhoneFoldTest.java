package com.asoft.ios;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Which phones fold like a book (PhoneFold.book), by the hinge and the screen the app is on. */
public class PhoneFoldTest {
    @Test
    public void aBookOpenHalfOpenAndClosed() {
        assertTrue(PhoneFold.book(180f, 673, 841));
        assertTrue(PhoneFold.book(95f, 841, 673));
        assertTrue(PhoneFold.book(Float.NaN, 673, 841));
        assertTrue(PhoneFold.book(0f, 360, 870));
    }

    @Test
    public void aFlipPhoneIsNone() {
        assertFalse(PhoneFold.book(180f, 360, 880));
        assertFalse(PhoneFold.book(90f, 360, 880));
        assertFalse(PhoneFold.book(0f, 360, 374));
        assertFalse(PhoneFold.book(0f, 360, 400));
    }

    @Test
    public void whatIsNotKnownIsNoBook() {
        assertFalse(PhoneFold.book(Float.NaN, 360, 870));
        assertFalse(PhoneFold.book(0f, 0, 0));
    }
}
