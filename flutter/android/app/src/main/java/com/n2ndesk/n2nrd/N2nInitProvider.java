package com.n2ndesk.n2nrd;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;

/**
 * n2nrustdesk 初始化入口（不替换 RustDesk 的 MainApplication，避免其 Kotlin 代码中的
 * (application as MainApplication) 强转崩溃）。
 *
 * 利用 ContentProvider 在 Application.onCreate 之前创建的机制：
 *  预置 RustDesk 关键配置（允许 IP 直连、关闭版本更新检查）。
 * 界面完全由 Flutter 接管，不再挂载旧的原生叠层底栏。
 * 不对外暴露任何数据访问能力（exported=false，所有查询接口均为空实现）。
 */
public class N2nInitProvider extends ContentProvider {
    private static final String TAG = "N2nInitProvider";

    @Override
    public boolean onCreate() {
        try {
            Context ctx = getContext();
            if (ctx == null) {
                return true;
            }
            // 在 Rust 内核读取配置前写入默认选项
            RdConfigSeeder.seed(ctx);
        } catch (Throwable t) {
            Log.w(TAG, "init failed", t);
        }
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
