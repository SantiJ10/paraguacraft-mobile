package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LocalLoginFragment extends Fragment {
    public static final String TAG = "LOCAL_LOGIN_FRAGMENT";

    private final Pattern mUsernameValidationPattern;
    private EditText mUsernameEditText;

    public LocalLoginFragment(){
        super(R.layout.fragment_local_login);
        mUsernameValidationPattern = Pattern.compile("^[a-zA-Z0-9_]*$");
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        mUsernameEditText = view.findViewById(R.id.login_edit_email);
        view.findViewById(R.id.login_button).setOnClickListener(v -> {
            String trimmed = mUsernameEditText.getText().toString().trim();
            if(!checkEditText(trimmed)) {
                Context context = v.getContext();
                Tools.dialog(context, context.getString(R.string.local_login_bad_username_title), context.getString(R.string.local_login_bad_username_text));
                return;
            }

            ExtraCore.setValue(ExtraConstants.MOJANG_LOGIN_TODO, new String[]{
                    trimmed, "" });

            Tools.backToMainMenu(requireActivity());
        });
    }


    /** @return Whether the username is eligible to create a local account */
    private boolean checkEditText(String text){
        Matcher matcher = mUsernameValidationPattern.matcher(text);
        if (text.isEmpty() || text.length() < 3 || text.length() > 16 || !matcher.find()) {
            return false;
        }
        File dir = new File(Tools.DIR_ACCOUNT_NEW);
        String[] existing = dir.list();
        if (existing != null) {
            String want = (text + ".json").toLowerCase(java.util.Locale.ROOT);
            for (String f : existing) {
                if (f != null && f.toLowerCase(java.util.Locale.ROOT).equals(want)) {
                    return false;
                }
            }
        }
        return true;
    }
}
