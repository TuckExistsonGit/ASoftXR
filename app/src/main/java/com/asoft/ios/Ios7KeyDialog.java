package com.asoft.ios;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;

/** Asks for the key of iOS 7.1.2's disk image and keeps it for the setup (Ios7Key). The field is not saved, suggested or filled in. */
final class Ios7KeyDialog {
    private Ios7KeyDialog() {}

    static void ask(Activity a, File root, Runnable saved) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(a, 22);
        col.setPadding(pad, Ui.dp(a, 8), pad, 0);
        col.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        Ui.text(a, col, "Apple's disk image of iOS 7.1.2 is encrypted, and the app has no key for it. Type or paste the key of its root "
                + "file system (build 11D257, iPhone6,1). " + Ios7Key.FORM + " It is deleted once the image is open.", 13.5f, Ui.DIM);
        EditText key = new EditText(a);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        key.setSaveEnabled(false);
        col.addView(key, Ui.top(Ui.dp(a, 10)));
        TextView error = Ui.text(a, col, "", 13.5f, Ui.RED);
        error.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 4));
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle("Key of the disk image")
                .setView(col)
                .setPositiveButton("Set up", null)
                .setNegativeButton("Cancel", null)
                .create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.setOnShowListener(x -> d.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (Ios7Key.clean(key.getText().toString()) == null) {
                error.setText(Ios7Key.FORM);
                return;
            }
            try {
                Ios7Key.store(root, key.getText().toString());
            } catch (IOException e) {
                error.setText(e.getMessage());
                return;
            }
            key.setText("");
            d.dismiss();
            saved.run();
        }));
        d.show();
    }
}
