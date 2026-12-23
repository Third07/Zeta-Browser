package com.third07.zetabrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TimePicker;

import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSession.PromptDelegate;
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BasePrompt;
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Web page dialogs: alerts, confirms, logins, drop-down lists, date and file pickers. */
final class Prompts implements PromptDelegate {
    static final int FILE_REQUEST = 41;

    private final Activity activity;
    private PromptDelegate.FilePrompt filePrompt;
    private GeckoResult<PromptResponse> fileResult;

    Prompts(Activity activity) { this.activity = activity; }

    /** Answers a prompt exactly once, including when the dialog is just closed. */
    private static final class Answer {
        final GeckoResult<PromptResponse> result = new GeckoResult<>();
        private final BasePrompt prompt;
        private boolean done;

        Answer(BasePrompt prompt) { this.prompt = prompt; }

        void send(PromptResponse response) {
            if (done) return;
            done = true;
            result.complete(response);
        }

        void cancel() {
            if (!done) send(prompt.dismiss());
        }
    }

    private GeckoResult<PromptResponse> show(AlertDialog.Builder builder, Answer answer) {
        if (activity.isFinishing()) answer.cancel();
        else {
            AlertDialog dialog = builder.create();
            dialog.setOnDismissListener(d -> answer.cancel());
            dialog.show();
        }
        return answer.result;
    }

    private AlertDialog.Builder builder(String title, String message) {
        AlertDialog.Builder b = new AlertDialog.Builder(activity);
        if (title != null && !title.isEmpty()) b.setTitle(title);
        if (message != null) b.setMessage(message);
        return b;
    }

    @Override public GeckoResult<PromptResponse> onAlertPrompt(GeckoSession s,
            PromptDelegate.AlertPrompt p) {
        return show(builder(p.title, p.message).setPositiveButton("OK", null), new Answer(p));
    }

    @Override public GeckoResult<PromptResponse> onButtonPrompt(GeckoSession s,
            PromptDelegate.ButtonPrompt p) {
        Answer a = new Answer(p);
        return show(builder(p.title, p.message)
                .setPositiveButton("OK", (d, w) ->
                        a.send(p.confirm(PromptDelegate.ButtonPrompt.Type.POSITIVE)))
                .setNegativeButton("Cancel", (d, w) ->
                        a.send(p.confirm(PromptDelegate.ButtonPrompt.Type.NEGATIVE))), a);
    }

    @Override public GeckoResult<PromptResponse> onTextPrompt(GeckoSession s,
            PromptDelegate.TextPrompt p) {
        Answer a = new Answer(p);
        EditText input = new EditText(activity);
        input.setText(p.defaultValue);
        return show(builder(p.title, p.message).setView(input)
                .setPositiveButton("OK", (d, w) -> a.send(p.confirm(input.getText().toString())))
                .setNegativeButton("Cancel", null), a);
    }

    @Override public GeckoResult<PromptResponse> onAuthPrompt(GeckoSession s,
            PromptDelegate.AuthPrompt p) {
        Answer a = new Answer(p);
        boolean passwordOnly = (p.authOptions.flags
                & PromptDelegate.AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD) != 0;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText user = new EditText(activity);
        user.setHint("Username");
        user.setSingleLine(true);
        user.setText(p.authOptions.username);
        EditText password = new EditText(activity);
        password.setHint("Password");
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (!passwordOnly) box.addView(user);
        box.addView(password);
        return show(builder(p.title, p.message).setView(box)
                .setPositiveButton("Sign in", (d, w) -> a.send(passwordOnly
                        ? p.confirm(password.getText().toString())
                        : p.confirm(user.getText().toString(), password.getText().toString())))
                .setNegativeButton("Cancel", null), a);
    }

    @Override public GeckoResult<PromptResponse> onChoicePrompt(GeckoSession s,
            PromptDelegate.ChoicePrompt p) {
        Answer a = new Answer(p);
        List<PromptDelegate.ChoicePrompt.Choice> choices = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        flatten(p.choices, "", choices, labels);
        CharSequence[] items = labels.toArray(new CharSequence[0]);
        AlertDialog.Builder b = builder(p.title, null);
        if (p.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE) {
            boolean[] checked = new boolean[items.length];
            for (int i = 0; i < items.length; i++) checked[i] = choices.get(i).selected;
            b.setMultiChoiceItems(items, checked, (d, i, value) -> checked[i] = value)
                    .setPositiveButton("OK", (d, w) -> {
                        List<String> ids = new ArrayList<>();
                        for (int i = 0; i < checked.length; i++) {
                            if (checked[i]) ids.add(choices.get(i).id);
                        }
                        a.send(p.confirm(ids.toArray(new String[0])));
                    })
                    .setNegativeButton("Cancel", null);
        } else {
            b.setItems(items, (d, i) -> {
                if (!choices.get(i).disabled) a.send(p.confirm(choices.get(i)));
            });
        }
        return show(b, a);
    }

    private void flatten(PromptDelegate.ChoicePrompt.Choice[] from, String indent,
            List<PromptDelegate.ChoicePrompt.Choice> choices, List<String> labels) {
        for (PromptDelegate.ChoicePrompt.Choice c : from) {
            if (c.separator) continue;
            if (c.items != null) flatten(c.items, indent + "    ", choices, labels);
            else {
                choices.add(c);
                labels.add(indent + c.label + (c.selected ? "  \u2713" : ""));
            }
        }
    }

    @Override public GeckoResult<PromptResponse> onDateTimePrompt(GeckoSession s,
            PromptDelegate.DateTimePrompt p) {
        Answer a = new Answer(p);
        AlertDialog.Builder b = builder(p.title, null).setNegativeButton("Cancel", null);
        if (p.type == PromptDelegate.DateTimePrompt.Type.DATE) {
            DatePicker picker = new DatePicker(activity);
            picker.setCalendarViewShown(false);
            b.setView(picker).setPositiveButton("OK", (d, w) -> {
                picker.clearFocus();
                a.send(p.confirm(String.format(Locale.US, "%04d-%02d-%02d", picker.getYear(),
                        picker.getMonth() + 1, picker.getDayOfMonth())));
            });
        } else if (p.type == PromptDelegate.DateTimePrompt.Type.TIME) {
            TimePicker picker = new TimePicker(activity);
            b.setView(picker).setPositiveButton("OK", (d, w) -> {
                picker.clearFocus();
                a.send(p.confirm(String.format(Locale.US, "%02d:%02d",
                        picker.getCurrentHour(), picker.getCurrentMinute())));
            });
        } else {
            EditText input = new EditText(activity);
            input.setText(p.defaultValue);
            b.setView(input).setPositiveButton("OK", (d, w) ->
                    a.send(p.confirm(input.getText().toString())));
        }
        return show(b, a);
    }

    @Override public GeckoResult<PromptResponse> onBeforeUnloadPrompt(GeckoSession s,
            PromptDelegate.BeforeUnloadPrompt p) {
        Answer a = new Answer(p);
        return show(builder("Leave this page?", "Changes you made may not be saved.")
                .setPositiveButton("Leave", (d, w) -> a.send(p.confirm(AllowOrDeny.ALLOW)))
                .setNegativeButton("Stay", (d, w) -> a.send(p.confirm(AllowOrDeny.DENY))), a);
    }

    @Override public GeckoResult<PromptResponse> onRepostConfirmPrompt(GeckoSession s,
            PromptDelegate.RepostConfirmPrompt p) {
        Answer a = new Answer(p);
        return show(builder("Send the form again?", "Reloading will resubmit your data.")
                .setPositiveButton("Resend", (d, w) -> a.send(p.confirm(AllowOrDeny.ALLOW)))
                .setNegativeButton("Cancel", (d, w) -> a.send(p.confirm(AllowOrDeny.DENY))), a);
    }

    @Override public GeckoResult<PromptResponse> onFilePrompt(GeckoSession s,
            PromptDelegate.FilePrompt p) {
        cancelFile();
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        if (p.type == PromptDelegate.FilePrompt.Type.MULTIPLE) {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        filePrompt = p;
        fileResult = new GeckoResult<>();
        GeckoResult<PromptResponse> result = fileResult;
        try {
            activity.startActivityForResult(Intent.createChooser(intent, "Choose file"),
                    FILE_REQUEST);
        } catch (ActivityNotFoundException e) {
            cancelFile();
        }
        return result;
    }

    private void cancelFile() {
        if (filePrompt != null) fileResult.complete(filePrompt.dismiss());
        filePrompt = null;
        fileResult = null;
    }

    void onFileResult(int resultCode, Intent data) {
        if (filePrompt == null) return;
        List<Uri> picked = new ArrayList<>();
        if (resultCode == Activity.RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    picked.add(data.getClipData().getItemAt(i).getUri());
                }
            } else if (data.getData() != null) picked.add(data.getData());
        }
        if (picked.isEmpty()) {
            cancelFile();
            return;
        }
        PromptDelegate.FilePrompt p = filePrompt;
        GeckoResult<PromptResponse> result = fileResult;
        filePrompt = null;
        fileResult = null;
        android.os.Handler ui = new android.os.Handler();
        // The engine needs real file paths, so copy each pick off the UI thread.
        new Thread(() -> {
            List<Uri> copies = new ArrayList<>();
            for (int i = 0; i < picked.size(); i++) {
                Uri copy = copy(picked.get(i), i);
                if (copy != null) copies.add(copy);
            }
            ui.post(() -> {
                if (copies.isEmpty()) result.complete(p.dismiss());
                else result.complete(p.confirm(activity, copies.toArray(new Uri[0])));
            });
        }).start();
    }

    private Uri copy(Uri uri, int index) {
        String name = null;
        try (Cursor c = activity.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) {}
        if (name == null) name = uri.getLastPathSegment();
        if (name == null) name = "upload";
        File dir = new File(activity.getCacheDir(), "uploads/" + System.nanoTime() + "-" + index);
        if (!dir.mkdirs()) return null;
        File file = new File(dir, name.replace('/', '_'));
        try (InputStream in = activity.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(file)) {
            byte[] buffer = new byte[16 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            return Uri.fromFile(file);
        } catch (Exception e) {
            return null;
        }
    }
}
