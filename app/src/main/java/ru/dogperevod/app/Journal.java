package ru.dogperevod.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Audio and annotations are private to the installation. CSV contains trials only. */
final class Journal extends SQLiteOpenHelper {
    Journal(Context ctx) { super(ctx, "dog.db", null, 2); }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE clips(id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL," +
                " label TEXT NOT NULL, pcm BLOB NOT NULL)");
        db.execSQL("CREATE TABLE bindings(cue INTEGER PRIMARY KEY, clip INTEGER NOT NULL UNIQUE" +
                " REFERENCES clips(id) ON DELETE CASCADE)");
        // Keep the original clip number in trials, even after the recording is removed.
        db.execSQL("CREATE TABLE trials(id INTEGER PRIMARY KEY, at INTEGER NOT NULL, cue INTEGER NOT NULL," +
                " clip INTEGER NOT NULL, random INTEGER NOT NULL, assisted INTEGER NOT NULL, reaction INTEGER NOT NULL)");
        createChoices(db);
    }

    private void createChoices(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE choices(id INTEGER PRIMARY KEY, at INTEGER NOT NULL," +
                " lhs TEXT NOT NULL, rhs TEXT NOT NULL, side INTEGER NOT NULL, followup INTEGER NOT NULL)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion == 1 && newVersion == 2) createChoices(db);
        else throw new IllegalStateException("Unsupported database version");
    }

    void choice(String left, String right, int side, int followup) {
        ContentValues v = new ContentValues();
        v.put("at", System.currentTimeMillis());
        v.put("lhs", left);
        v.put("rhs", right);
        v.put("side", side);
        v.put("followup", followup);
        getWritableDatabase().insertOrThrow("choices", null, v);
    }

    Cursor choices(String first, String second) {
        return getReadableDatabase().rawQuery("SELECT id,at,lhs,rhs,side,followup FROM choices " +
                "WHERE (lhs=? AND rhs=?) OR (lhs=? AND rhs=?) ORDER BY id DESC",
                new String[]{first, second, second, first});
    }

    void undoChoice(long id) {
        getWritableDatabase().delete("choices", "id=?", new String[]{Long.toString(id)});
    }

    static final class Clip {
        long id, time;
        String label;
        int binding;
    }

    List<Clip> clips() {
        List<Clip> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id, at, label, IFNULL(cue,-1) FROM clips" +
                " LEFT JOIN bindings ON clips.id=bindings.clip ORDER BY id DESC", null)) {
            while (c.moveToNext()) {
                Clip clip = new Clip();
                clip.id = c.getLong(0);
                clip.time = c.getLong(1);
                clip.label = c.getString(2);
                clip.binding = c.getInt(3);
                list.add(clip);
            }
        }
        return list;
    }

    void save(String label, short[] audio) {
        ContentValues values = new ContentValues();
        values.put("at", System.currentTimeMillis());
        values.put("label", label);
        values.put("pcm", Signals.encode(audio));
        getWritableDatabase().insertOrThrow("clips", null, values);
    }

    void delete(long id) {
        getWritableDatabase().delete("clips", "id=?", new String[]{Long.toString(id)});
    }

    void bind(int cue, long clip) {
        if (cue < 0) {
            getWritableDatabase().delete("bindings", "clip=?", new String[]{Long.toString(clip)});
        } else {
            ContentValues values = new ContentValues();
            values.put("cue", cue);
            values.put("clip", clip);
            getWritableDatabase().replaceOrThrow("bindings", null, values);
        }
    }

    short[] audio(long id) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT pcm FROM clips WHERE id=?",
                new String[]{Long.toString(id)})) {
            if (!c.moveToFirst()) throw new IllegalArgumentException();
            return Signals.decode(c.getBlob(0));
        }
    }

    void trial(long at, int cue, long clip, boolean random, boolean assisted, int reaction) {
        ContentValues v = new ContentValues();
        v.put("at", at);
        v.put("cue", cue);
        v.put("clip", clip);
        v.put("random", random);
        v.put("assisted", assisted);
        v.put("reaction", reaction);
        getWritableDatabase().insertOrThrow("trials", null, v);
    }

    void undo(long id) {
        getWritableDatabase().delete("trials", "id=?", new String[]{Long.toString(id)});
    }

    Cursor trials() {
        return getReadableDatabase().rawQuery(
                "SELECT id,at,cue,clip,random,assisted,reaction FROM trials ORDER BY id DESC", null);
    }

    void export(OutputStream out) throws IOException {
        out.write(("\ufeffВремя UTC;Сигнал;Запись ID (0 = стандарт);Случайная проба;" +
                "Подсказка;Реакция\r\n").getBytes(StandardCharsets.UTF_8));
        try (Cursor c = trials()) {
            while (c.moveToNext()) {
                String row = java.time.Instant.ofEpochMilli(c.getLong(1)) + ";" +
                        Cue.nameOf(c.getInt(2)) + ";" + c.getLong(3) + ";" +
                        c.getInt(4) + ";" + c.getInt(5) + ";" + Cue.reactionOf(c.getInt(6)) + "\r\n";
                out.write(row.getBytes(StandardCharsets.UTF_8));
            }
        }
    }
}
