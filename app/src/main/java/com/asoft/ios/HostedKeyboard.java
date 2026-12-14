package com.asoft.ios;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;

/**
 * The rootless mode's on-screen keyboard for macOS: Android's own keyboard, typing into a view that sends what it types to
 * the guest (HostedMacKeys), and the row of Mac keys (HostedKeyRow) on top of it. Shown and hidden from the bar.
 */
final class HostedKeyboard {
    private final Activity activity;
    private final HostedMacKeys keys;
    private final HostedKeyRow row;
    private final Typist typist;
    private boolean shown;
    /** Android's keyboard came up since the row was shown: when it goes, the row goes too. */
    private boolean imeSeen;

    HostedKeyboard(Activity activity, FrameLayout frame, HostedMacKeys.Sink sink) {
        this.activity = activity;
        keys = new HostedMacKeys(sink);
        typist = new Typist(activity);
        row = new HostedKeyRow(activity, keys, this::hide);
        frame.addView(typist, new FrameLayout.LayoutParams(1, 1));
        // the keyboard's height comes to the window as an inset (never a panned window: the guest's picture stays put)
        activity.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        // Before Android 11 an app does not learn where the keyboard is: the row stays at the top there.
        int edge = Build.VERSION.SDK_INT >= 30 ? Gravity.BOTTOM : Gravity.TOP;
        frame.addView(row, new FrameLayout.LayoutParams(-1, -2, edge | Gravity.CENTER_HORIZONTAL));
        row.setVisibility(View.GONE);
        if (Build.VERSION.SDK_INT >= 30) {
            row.setOnApplyWindowInsetsListener((v, insets) -> {
                placeAbove(insets);
                return insets;
            });
        }
    }

    @android.annotation.TargetApi(30)
    private void placeAbove(WindowInsets insets) {
        boolean ime = insets.isVisible(WindowInsets.Type.ime());
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) row.getLayoutParams();
        int bottom = ime ? insets.getInsets(WindowInsets.Type.ime()).bottom : 0;
        if (lp.bottomMargin != bottom) {
            lp.bottomMargin = bottom;
            row.setLayoutParams(lp);
        }
        if (ime) {
            imeSeen = true;
        } else if (shown && imeSeen) {
            row.post(this::hide);               // closed with Android's back or its own key
        }
    }

    boolean shown() {
        return shown;
    }

    void toggle() {
        if (shown) {
            hide();
        } else {
            show();
        }
    }

    private InputMethodManager imm() {
        return (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
    }

    void show() {
        shown = true;
        imeSeen = false;
        row.setVisibility(View.VISIBLE);
        typist.requestFocus();
        typist.post(() -> {
            if (shown) {
                imm().showSoftInput(typist, 0);
                row.requestApplyInsets();
            }
        });
    }

    void hide() {
        if (!shown) {
            return;
        }
        shown = false;
        row.cancel();
        keys.releaseAll();
        imm().hideSoftInputFromWindow(typist.getWindowToken(), 0);
        typist.clearFocus();
        row.setVisibility(View.GONE);
    }

    /** A touch on the picture ended: the modifiers latched for it (a Command click) are released. */
    void clicked() {
        if (shown) {
            keys.used();
        }
    }

    /** The key code of one of Android's keys that is no character; 0: not one. */
    private static int special(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                return HostedMacKeys.ENTER;
            case KeyEvent.KEYCODE_DEL:
                return HostedMacKeys.BACKSPACE;
            case KeyEvent.KEYCODE_TAB:
                return HostedMacKeys.TAB;
            case KeyEvent.KEYCODE_ESCAPE:
                return HostedMacKeys.ESC;
            case KeyEvent.KEYCODE_DPAD_UP:
                return HostedMacKeys.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return HostedMacKeys.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return HostedMacKeys.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return HostedMacKeys.RIGHT;
            default:
                return 0;
        }
    }

    /** What Android's keyboard types into: a text field with no text of its own, one point in size. */
    private final class Typist extends View {
        Typist(Context context) {
            super(context);
            setFocusable(true);
            setFocusableInTouchMode(true);
        }

        @Override
        public boolean onCheckIsTextEditor() {
            return true;
        }

        @Override
        public InputConnection onCreateInputConnection(EditorInfo out) {
            // A visible password: Android's keyboards then send what is typed as it is typed, with no suggestions.
            out.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
            out.imeOptions = EditorInfo.IME_ACTION_NONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN
                    | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
            return new BaseInputConnection(this, false) {
                @Override
                public boolean commitText(CharSequence text, int newCursorPosition) {
                    keys.commit(text);
                    return true;
                }

                @Override
                public boolean setComposingText(CharSequence text, int newCursorPosition) {
                    keys.compose(text);
                    return true;
                }

                @Override
                public boolean finishComposingText() {
                    keys.finish();
                    return true;
                }

                @Override
                public boolean deleteSurroundingText(int before, int after) {
                    keys.finish();
                    keys.delete(before);
                    return true;
                }

                @Override
                public boolean sendKeyEvent(KeyEvent event) {
                    int code = special(event.getKeyCode());
                    boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
                    if (code != 0) {
                        if (!down) {
                            keys.release(code);
                        } else if (event.getRepeatCount() == 0) {
                            keys.finish();
                            keys.press(code);
                        }
                    } else if (down && event.getUnicodeChar() != 0) {
                        keys.commit(String.valueOf((char) event.getUnicodeChar()));
                    }
                    return true;
                }
            };
        }
    }
}
