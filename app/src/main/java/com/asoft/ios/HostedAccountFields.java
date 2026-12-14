package com.asoft.ios;

/**
 * The account form's rules that are not views (HostedAccountDialog draws it): the account name follows the full name while the user has not
 * written one of their own, and the words of the form. The password is not here: the dialog hands it to HostedMacAccount as char[] and
 * nothing in this class ever sees one. No Android classes (HostedAccountFieldsTest).
 */
final class HostedAccountFields {
    static final String TITLE = "Your Mac's account";
    static final String FULL_NAME = "Full name", ACCOUNT_NAME = "Account name", PASSWORD = "Password", AGAIN = "Password again";
    static final String AUTO_LOGIN = "Log in automatically";
    static final String PASSWORD_NOTE = "macOS asks for this password, for example when you install an app. ASoftware cannot show it again.";
    static final String OK = "Set up", CANCEL = "Cancel";

    private String suggested = "";
    private boolean edited;

    /**
     * The full name changed: the account name to put in its field, or null when the user has written their own (it stays). The first
     * call and every one while the name is not the user's give HostedMacAccount.suggest of the full name.
     */
    String fullNameChanged(String fullName) {
        if (edited) {
            return null;
        }
        suggested = HostedMacAccount.suggest(fullName);
        return suggested;
    }

    /**
     * The user typed in the account name field (not the form's own fill): @text is what is there now. A name that is not what the form
     * suggested is the user's; an emptied field gives the form's suggestion back (it follows the full name again).
     */
    void nameTyped(String text) {
        edited = !text.isEmpty() && !text.equals(suggested);
    }

    boolean edited() {
        return edited;
    }
}
