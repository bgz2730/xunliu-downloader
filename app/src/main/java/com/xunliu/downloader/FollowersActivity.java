package com.xunliu.downloader;

import android.content.Intent;
import android.os.Bundle;

import com.xunliu.downloader.log.Track;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/** 某个作者的关注者 / 正在关注名单，点某人再进 TA 的主页。 */
public class FollowersActivity extends AppCompatActivity {

    public static final String EXTRA_LOGIN = "login";
    public static final String EXTRA_FOLLOWERS = "followers";

    private final List<Owner> items = new ArrayList<>();
    private UsersAdapter adapter;
    private View content;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_followers);
        Backdrop.install(this);
        Anim.pageIn(this);   // 页面进场：内容逐层浮上来
        Ui.bars(this, Prefs.dark(this));
        // 2.30.288：关注者/正在关注这一层也换成那张卡 —— 跟搜索卡、详情卡、作者卡同一份数据
        Sheet.pierceScreen(this, R.id.root);

        content = findViewById(R.id.content);
        final String login = getIntent().getStringExtra(EXTRA_LOGIN);
        final boolean followers = getIntent().getBooleanExtra(EXTRA_FOLLOWERS, true);
        if (TextUtils.isEmpty(login)) {
            finish();
            return;
        }

        TextView title = findViewById(R.id.title);
        TextView sub = findViewById(R.id.sub);
        TextView empty = findViewById(R.id.empty);
        title.setText(followers ? "关注者" : "正在关注");
        sub.setText("@" + login);

        RecyclerView list = findViewById(R.id.userList);
        list.setLayoutManager(new LinearLayoutManager(this));
        // 列表底部内距跟搜索列表同一口径，最后一条能贴到卡底
        list.setClipToPadding(false);
        list.setPadding(list.getPaddingLeft(), list.getPaddingTop(),
                list.getPaddingRight(), Sheet.listBottom(this));
        list.setItemAnimator(null);
        adapter = new UsersAdapter(items, new UsersAdapter.Callback() {
            @Override
            public void onUserClick(Owner o) {
                Intent i = new Intent(FollowersActivity.this, AuthorActivity.class);
                i.putExtra(AuthorActivity.EXTRA_LOGIN, o.login);
                startActivity(i);
            }
        });
        list.setAdapter(adapter);

        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        GithubClient.connections(login, followers, new GithubClient.Callback<List<Owner>>() {
            @Override
            public void onResult(List<Owner> data, String error) {
                items.clear();
                if (data != null) items.addAll(data);
                adapter.notifyDataSetChanged();
                empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
                empty.setText(error == null ? "这里还没有人" : error);
            }
        });

        applyInsets();
    }

    private void applyInsets() {
        final View rootView = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(rootView, new androidx.core.view.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsetsCompat onApplyWindowInsets(View v, WindowInsetsCompat insets) {
                androidx.core.graphics.Insets bars = insets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                if (content != null) {
                    content.setPadding(Ui.dp(FollowersActivity.this, 20),
                            bars.top + Ui.dp(FollowersActivity.this, 12),
                            Ui.dp(FollowersActivity.this, 20),
                            Ui.dp(FollowersActivity.this, 40) + bars.bottom);
                }
                return insets;
            }
        });
        ViewCompat.requestApplyInsets(rootView);
    }

    /** 简单的人员列表适配器。 */
    static class UsersAdapter extends RecyclerView.Adapter<UsersAdapter.H> {

        interface Callback {
            void onUserClick(Owner o);
        }

        private final List<Owner> data;
        private final Callback cb;

        UsersAdapter(List<Owner> data, Callback cb) {
            this.data = data;
            this.cb = cb;
        }

        class H extends RecyclerView.ViewHolder {
            android.widget.ImageView avatar;
            TextView login;
            TextView letter;
            View card;

            H(View v) {
                super(v);
                card = v.findViewById(R.id.userCard);
                avatar = v.findViewById(R.id.userAvatar);
                login = v.findViewById(R.id.userLogin);
                letter = v.findViewById(R.id.userLetter);
            }
        }

        @NonNull
        @Override
        public H onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new H(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_user, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull H h, int position) {
            final Owner o = data.get(position);
            h.card.setBackground(Ui.glass(h.itemView.getContext(), 18f));
            h.login.setText("@" + o.login);
            h.letter.setText(o.login.isEmpty() ? "?" : o.login.substring(0, 1).toUpperCase());
            h.avatar.setImageDrawable(null);
            h.avatar.setVisibility(View.GONE);
            h.letter.setVisibility(View.VISIBLE);
            if (!TextUtils.isEmpty(o.avatarUrl)) {
                final String url = o.avatarUrl;
                android.graphics.Bitmap cached = ImageLoader.cached(url);
                if (cached != null) {
                    h.avatar.setImageDrawable(RepoSheet.circle((AppCompatActivity) h.itemView.getContext(), cached));
                    h.avatar.setVisibility(View.VISIBLE);
                    h.letter.setVisibility(View.GONE);
                } else {
                    h.avatar.setTag(url);
                    final android.widget.ImageView iv = h.avatar;
                    final TextView lt = h.letter;
                    ImageLoader.load(url, new ImageLoader.Callback() {
                        @Override
                        public void onLoaded(android.graphics.Bitmap bmp) {
                            if (bmp == null || iv.getTag() == null || !iv.getTag().equals(url)) return;
                            iv.setImageDrawable(RepoSheet.circle((AppCompatActivity) iv.getContext(), bmp));
                            iv.setVisibility(View.VISIBLE);
                            lt.setVisibility(View.GONE);
                        }
                    });
                }
            }
            h.card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Track.click("FollowersActivity", "用户 " + o.login);
                    if (cb != null) cb.onUserClick(o);
                }
            });
        }

        @Override
        public int getItemCount() {
            return data.size();
        }
    }
}
