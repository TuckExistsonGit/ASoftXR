package com.asoft.ios;

import android.app.Activity;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/**
 * The one optional text box before a report goes anywhere (ReportDescription): what happened, in the user's words. "Continue"
 * hands on what was typed, empty or not; closing the box with Back or a tap outside sends nothing on.
 */
final class ReportAsk {
    private ReportAsk() {}

    /** @holdsError false: a line above the box says that the logs hold no error. @then gets the text as typed (never null). */
    static void ask(Activity a, boolean holdsError, Consumer<String> then) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(a, 4), Ui.dp(a, 4), Ui.dp(a, 4), 0);
        if (ReportDescription.showNoError(holdsError)) {
            TextView hint = new TextView(a);
            hint.setText(ReportDescription.NO_ERROR);
            hint.setTextSize(14);
            hint.setTextColor(Ui.TEXT);
            hint.setPadding(0, 0, 0, Ui.dp(a, 10));
            col.addView(hint);
        }
        EditText field = new EditText(a);
        field.setHint(ReportDescription.QUESTION);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setMinLines(3);
        field.setMaxLines(8);
        field.setGravity(android.view.Gravity.TOP);
        field.setTextColor(Ui.TEXT);
        field.setHintTextColor(Ui.FAINT);
        col.addView(field, new LinearLayout.LayoutParams(-1, -2));
        new Ask(a)
                .setTitle(a.getString(R.string.logs_describe_title))
                .setView(col)
                .setPositiveButton(a.getString(R.string.logs_continue_button), (d, w) -> then.accept(field.getText().toString()))
                .setNegativeButton(a.getString(R.string.common_cancel), null)
                .show();
    }
}
