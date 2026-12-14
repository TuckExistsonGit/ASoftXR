package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The account form's name field: it follows the full name until the user writes their own. */
public class HostedAccountFieldsTest {
    @Test
    public void theAccountNameFollowsTheFullNameWhileItIsNotEdited() {
        HostedAccountFields f = new HostedAccountFields();
        assertEquals("o", f.fullNameChanged("Ö"));
        assertEquals("omercag", f.fullNameChanged("Ömer Çağ"));
        assertFalse(f.edited());
        // the form's own fill comes back as typing in the name field: it is not the user's
        f.nameTyped("omercag");
        assertFalse(f.edited());
        assertEquals("omercagatay", f.fullNameChanged("Ömer Çağatay"));
    }

    @Test
    public void aNameTheUserWroteStays() {
        HostedAccountFields f = new HostedAccountFields();
        f.fullNameChanged("Ada Lovelace");
        f.nameTyped("countess");
        assertTrue(f.edited());
        assertNull(f.fullNameChanged("Ada King Lovelace"));
        assertNull(f.fullNameChanged(""));
    }

    @Test
    public void anEmptiedNameFollowsAgain() {
        HostedAccountFields f = new HostedAccountFields();
        f.fullNameChanged("Ada Lovelace");
        f.nameTyped("countess");
        f.nameTyped("");
        assertFalse(f.edited());
        assertEquals("adalovelace", f.fullNameChanged("Ada Lovelace"));
    }

    @Test
    public void theFormsWordsAreTheDesigns() {
        assertEquals("macOS asks for this password, for example when you install an app. ASoftware cannot show it again.",
                HostedAccountFields.PASSWORD_NOTE);
        assertEquals("Log in automatically", HostedAccountFields.AUTO_LOGIN);
    }
}
