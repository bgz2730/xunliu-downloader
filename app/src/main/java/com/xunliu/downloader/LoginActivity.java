package com.xunliu.downloader;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;

/**
 * 登录 / 注册（唯一入口页，未登录进不了主界面）。
 * <p>
 * 账号由用户自己定（邮箱、手机号、昵称都行），密码 6 位起；全部只落本机 xl_auth，不联网、不上传。
 * 布局沿用 activity_login.xml 的骨架（tabLogin / loginUser / loginPass / loginPass2 / loginBtn / loginTip），
 * 这里只负责皮肤和校验。
 */
public class LoginActivity extends AppCompatActivity {

    private boolean reg;
    private EditText etUser, etPass, etPass2;
    private TextView tabLogin, tabRegister, btn, tip, title;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_login);
        Ui.bars(this, Prefs.dark(this));

        View card = findViewById(R.id.card);
        if (card != null) card.setBackground(Ui.auroraCard(this, 26f));

        etUser = findViewById(R.id.loginUser);
        etPass = findViewById(R.id.loginPass);
        etPass2 = findViewById(R.id.loginPass2);
        tabLogin = findViewById(R.id.tabLogin);
        tabRegister = findViewById(R.id.tabRegister);
        btn = findViewById(R.id.loginBtn);
        tip = findViewById(R.id.loginTip);
        title = findViewById(R.id.cardTitle);

        // 输入框给一圈淡玻璃，光有下划线在极光底上几乎看不见
        for (EditText e : new EditText[]{etUser, etPass, etPass2}) {
            e.setBackground(Ui.subtle(this, 14f));
        }
        btn.setBackground(Ui.gradient(this, 999f, 0xFF5B93F8, 0xFF3B7BF6));
        btn.setTextColor(0xFFFFFFFF);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                submit();
            }
        });
        tabLogin.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (reg) applyMode(false);
            }
        });
        tabRegister.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!reg) applyMode(true);
            }
        });

        // 本机一个账号都没有 → 直接落在注册；有账号 → 落在登录
        applyMode(!Auth.hasAnyUser(this));
        // 上一次登录过的账号名先填上，省一次输入
        if (!reg) {
            String last = Auth.current(this);
            if (last != null) etUser.setText(last);
            etPass.requestFocus();
        }
    }

    private void applyMode(boolean register) {
        reg = register;
        title.setText(register ? "注册新账号" : "登录");
        btn.setText(register ? "注册并进入" : "进入迅流下载");
        etPass2.setVisibility(register ? View.VISIBLE : View.GONE);
        etPass.setHint(register ? "密码（至少 6 位）" : "密码");
        tabLogin.setBackground(register ? Ui.subtle(this, 999f) : Ui.gradient(this, 999f, 0xFF5B93F8, 0xFF3B7BF6));
        tabLogin.setTextColor(register ? Ui.textSecondary(this) : 0xFFFFFFFF);
        tabRegister.setBackground(register ? Ui.gradient(this, 999f, 0xFF5B93F8, 0xFF3B7BF6) : Ui.subtle(this, 999f));
        tabRegister.setTextColor(register ? 0xFFFFFFFF : Ui.textSecondary(this));
        tip.setTextColor(Ui.textSoft(this));
        if (register) {
            tip.setText("账号自己定：邮箱、手机号、昵称都行；密码 6 位起。\n只存本机数据库，不联网、不上传，卸载即清空");
        } else {
            int n = Auth.userCount(this);
            tip.setText(n > 0
                    ? "本机已注册 " + n + " 个账号，输入账号和密码进入"
                    : "还没有账号，点「注册新账号」建一个");
        }
    }

    private void submit() {
        String u = etUser.getText().toString().trim();
        String p = etPass.getText().toString();
        String p2 = etPass2.getText().toString();
        String err = reg ? Auth.register(this, u, p, p2) : Auth.login(this, u, p);
        if (err != null) {
            tip.setTextColor(0xFFE5484D);
            tip.setText(err);
            return;
        }
        Auth.touch(this);
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    @Override
    public void onBackPressed() {
        // 登录页是栈底：返回就是离开 App，不做「跳过登录」
        moveTaskToBack(true);
    }
}
