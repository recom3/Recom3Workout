package com.recom3.workout;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.IOException;
import java.util.concurrent.*;

/** Small native form supports DPAD, soft keyboards and paired keyboards without a WebView. */
public final class WebAccountActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler();
    private DirectWebSync web;
    private EditText email, password;
    private CheckBox remember;
    private RememberedAccount vault;
    private TextView status;
    private Button login, logout, retry, forget;
    private boolean busy, foreground, loaded, changingRemember, stickyError;
    private String error = "", errorStatus = "";
    private final Runnable refresh = new Runnable() {
        public void run() { if (!busy) update(); handler.postDelayed(this, 1000); }
    };
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        web = WorkoutSync.get(this).web();
        vault = new RememberedAccount(getFilesDir(), new AndroidVaultKeys(this));
        ScrollView scroll = new ScrollView(this);
        LinearLayout form = new LinearLayout(this); form.setOrientation(LinearLayout.VERTICAL); form.setPadding(12, 4, 12, 8);
        scroll.setBackgroundColor(android.graphics.Color.rgb(8, 29, 39)); scroll.addView(form);
        TextView title = text("RECOM3 WEB · WI-FI FALLBACK", 17); form.addView(title);
        ((WorkoutApp) getApplication()).addPhonePicker(this, form);
        form.addView(text("ICE3 first. Sign in to send pending results to this account and download its routine over Wi-Fi.", 13));
        form.addView(text("Email", 14));
        email = input("Recom3 email", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        email.setImeOptions(EditorInfo.IME_ACTION_NEXT | EditorInfo.IME_FLAG_NO_EXTRACT_UI); form.addView(email);
        form.addView(text("Password", 14));
        password = input("Password", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        password.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(50) }); form.addView(password);
        remember = new CheckBox(this); remember.setSaveEnabled(false); remember.setTextSize(14);
        remember.setTextColor(Color.rgb(8, 29, 39)); remember.setBackgroundColor(Color.rgb(241, 249, 252)); remember.setPadding(8, 4, 8, 4);
        remember.setText(vault.available() ? "Remember account (encrypted)" : "Remember unavailable on this device"); form.addView(remember);
        status = text("", 13); form.addView(status);
        login = button(form, "Sign in & enable Wi-Fi", new View.OnClickListener() {
            public void onClick(View view) {
                if (busy) return;
                final String address = email.getText().toString();
                final char[] secret = password.getText().toString().toCharArray(); password.setText("");
                final boolean keep = remember.isChecked() && vault.available();
                execute(new Job() { public String run() throws IOException {
                    String message = RememberedLogin.signIn(vault, new RememberedLogin.Authentication() {
                        public void signIn(String username, char[] password) throws IOException { web.login(username, password); }
                    }, address, secret, keep);
                    WorkoutSync.get(WebAccountActivity.this).retrySaved(); return message;
                } }, secret, true);
            }
        });
        retry = button(form, "Sync now (ICE3 first)", new View.OnClickListener() {
            public void onClick(View view) { error = ""; stickyError = false; web.requestDownload(); WorkoutSync.get(WebAccountActivity.this).retrySaved(); update(); }
        });
        logout = button(form, "Sign out · keep local workouts", new View.OnClickListener() {
            public void onClick(View view) {
                clearFields();
                execute(new Job() { public String run() throws IOException {
                    return RememberedLogin.signOut(vault, new RememberedLogin.Logout() {
                        public void signOut() throws IOException { web.logout(); }
                    });
                } }, null);
            }
        });
        forget = button(form, "Forget saved account", new View.OnClickListener() {
            public void onClick(View view) { clearFields(); forgetSaved(); }
        });
        remember.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton button, boolean checked) {
                if (!checked && !busy && !changingRemember) { password.setText(""); forgetSaved(); }
            }
        });
        button(form, "Back to Workout", new View.OnClickListener() { public void onClick(View view) { finish(); } });
        setContentView(scroll); update();
    }
    private void clearFields() {
        email.setText(""); password.setText(""); changingRemember = true; remember.setChecked(false); changingRemember = false;
    }
    private void forgetSaved() {
        execute(new Job() { public String run() throws IOException { vault.forget(); return "Saved account forgotten · current token kept"; } }, null);
    }
    private void loadRemembered() {
        if (loaded || busy || !vault.available()) return;
        busy = true; controls(); status.setText("Loading saved account…");
        worker.execute(new Runnable() {
            public void run() {
                RememberedAccount.Credentials value = null; String message = null;
                try { value = vault.load(); } catch (IOException unavailable) { message = "Saved account unavailable · forget and sign in again"; }
                final RememberedAccount.Credentials saved = value; final String notice = message;
                handler.post(new Runnable() { public void run() {
                    try {
                        busy = false; loaded = foreground;
                        if (isFinishing() || !foreground) return;
                        if (saved != null) {
                            email.setText(saved.username); password.setText(java.nio.CharBuffer.wrap(saved.password));
                            changingRemember = true; remember.setChecked(true); changingRemember = false;
                        }
                        error = notice == null ? "" : notice; stickyError = notice != null;
                        errorStatus = web.status(); controls(); update();
                        if (saved == null) email.requestFocus(); else login.requestFocus();
                    } finally { if (saved != null) saved.clear(); }
                } });
            }
        });
    }
    private EditText input(String hint, int type) {
        final EditText field = new EditText(this);
        field.setInputType(type); field.setSingleLine(true); field.setTextSize(18); field.setSaveEnabled(false);
        field.setTextColor(Color.rgb(8, 29, 39)); field.setHintTextColor(Color.rgb(65, 85, 95));
        field.setHint(hint); field.setCursorVisible(true);
        field.setHighlightColor(Color.rgb(76, 227, 155)); field.setMinHeight(48);
        field.setBackgroundDrawable(inputBackground(false)); field.setPadding(12, 8, 12, 8);
        field.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View view, boolean focused) { field.setBackgroundDrawable(inputBackground(focused)); }
        });
        return field;
    }
    private GradientDrawable inputBackground(boolean focused) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.rgb(241, 249, 252)); background.setCornerRadius(4);
        background.setStroke(2, focused ? Color.rgb(76, 227, 155) : Color.rgb(160, 193, 205));
        return background;
    }
    private TextView text(String value, int size) { TextView view = new TextView(this); view.setText(value); view.setTextSize(size); view.setTextColor(android.graphics.Color.WHITE); return view; }
    private Button button(LinearLayout parent, String title, View.OnClickListener action) {
        Button button = new Button(this); button.setText(title); button.setTextSize(13); button.setOnClickListener(action); parent.addView(button); return button;
    }
    private interface Job { String run() throws IOException; }
    private void controls() {
        login.setEnabled(!busy); retry.setEnabled(!busy); forget.setEnabled(!busy);
        remember.setEnabled(!busy && vault.available()); email.setEnabled(!busy); password.setEnabled(!busy);
        logout.setEnabled(!busy && !web.owner().isEmpty());
    }
    private void execute(Job job, char[] secret) { execute(job, secret, false); }
    private void execute(final Job job, final char[] secret, final boolean closeAfterSuccess) {
        error = ""; stickyError = false;
        busy = true; controls(); status.setText("Working…");
        worker.execute(new Runnable() {
            public void run() {
                String message = null; boolean issue = true;
                try { message = job.run(); issue = message != null && message.contains("could not"); }
                catch (CloudApi.Failure failure) { message = failure.http == 401 ? "Sign-in failed · check email/password" : "Web unavailable · try again"; }
                catch (javax.net.ssl.SSLException failure) { message = "HTTPS certificate/secure connection failed"; }
                catch (IOException failure) { message = "Connection/account unavailable · check Wi-Fi and sign in again"; }
                catch (SecurityException failure) { message = "Network/storage permission unavailable"; }
                finally { if (secret != null) java.util.Arrays.fill(secret, '\0'); }
                final String result = message;
                final boolean persistent = issue;
                handler.post(new Runnable() { public void run() {
                    if (isFinishing()) return;
                    busy = false;
                    if (closeAfterSuccess && !persistent) {
                        Toast.makeText(WebAccountActivity.this, result == null ? "Signed in" : result, Toast.LENGTH_SHORT).show();
                        finish(); return;
                    }
                    controls();
                    error = result == null ? "" : result; stickyError = persistent; errorStatus = web.status(); update();
                } });
            }
        });
    }
    private void update() {
        if (!stickyError && !errorStatus.equals(web.status())) error = "";
        status.setText(error.isEmpty() ? (web.signedIn() ? "Account " + web.owner() + " · " : "") + web.status() : error);
        logout.setEnabled(!busy && !web.owner().isEmpty());
    }
    @Override protected void onResume() {
        super.onResume();
        ((WorkoutApp) getApplication()).resumeBridge();
        foreground = true; controls(); loadRemembered(); handler.postDelayed(refresh, 1000);
    }
    @Override protected void onPause() {
        ((WorkoutApp) getApplication()).pauseBridge();
        foreground = false; loaded = false; handler.removeCallbacks(refresh); password.setText(""); super.onPause();
    }
    @Override protected void onDestroy() { worker.shutdown(); super.onDestroy(); }
}
