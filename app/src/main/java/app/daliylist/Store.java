package app.daliylist;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.time.LocalDate;
import java.util.*;

final class Store extends SQLiteOpenHelper {
    Store(Context c) { super(c, "lists.db", null, 3); }
    public void onConfigure(SQLiteDatabase db) { db.setForeignKeyConstraintsEnabled(true); }
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE task(id INTEGER PRIMARY KEY AUTOINCREMENT,title TEXT NOT NULL,kind TEXT NOT NULL,start TEXT NOT NULL,end TEXT NOT NULL,achieved INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE done(task INTEGER REFERENCES task(id) ON DELETE CASCADE,day TEXT NOT NULL,PRIMARY KEY(task,day))");
        addSchedule(db);
        addParts(db);
    }
    private void addSchedule(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE task ADD COLUMN period INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE task ADD COLUMN times TEXT NOT NULL DEFAULT '22:00'");
        db.execSQL("CREATE TABLE sent(task INTEGER REFERENCES task(id) ON DELETE CASCADE,day TEXT NOT NULL,slot TEXT NOT NULL,PRIMARY KEY(task,day,slot))");
    }
    private void addParts(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE task ADD COLUMN unit TEXT NOT NULL DEFAULT ''");
        db.execSQL("CREATE TABLE part(id INTEGER PRIMARY KEY AUTOINCREMENT,task INTEGER NOT NULL REFERENCES task(id) ON DELETE CASCADE,pos INTEGER NOT NULL,title TEXT NOT NULL,amount TEXT NOT NULL,date TEXT NOT NULL,time TEXT NOT NULL)");
        db.execSQL("CREATE INDEX part_task ON part(task,pos)");
        db.execSQL("CREATE TABLE part_done(part INTEGER NOT NULL REFERENCES part(id) ON DELETE CASCADE,scope TEXT NOT NULL,PRIMARY KEY(part,scope))");
    }
    public void onUpgrade(SQLiteDatabase db,int oldV,int newV) {
        if(oldV==1) {
            db.execSQL("ALTER TABLE sent RENAME TO old_sent");
            addSchedule(db);
            db.execSQL("INSERT INTO sent SELECT task,day,'22:00' FROM old_sent");
            db.execSQL("DROP TABLE old_sent");
        }
        if(oldV<3) addParts(db);
    }
    static class Task {
        long id; String title,kind; LocalDate start,end; boolean achieved,done; int count,period; String times; Set<String> sent;
        String unit;
        String planId;
        int revision;
        boolean joint, mine;
        String tag(){return planId==null?Long.toString(id):planId;}
        List<Part> parts=new ArrayList<>();
        boolean active(LocalDate day) { return day.equals(Rules.occurrence(kind,start,end,period,day)); }
        boolean wish() { return kind.equals("wish"); }
    }
    List<Task> all(LocalDate day) {
        ArrayList<Task> rows=new ArrayList<>();
        String sql="SELECT id,title,kind,start,end,achieved,period,times,EXISTS(SELECT 1 FROM done WHERE task=t.id AND day=?),(SELECT GROUP_CONCAT(slot) FROM sent WHERE task=t.id AND day=?),(SELECT COUNT(*) FROM done WHERE task=t.id) ,unit FROM task t ORDER BY t.id DESC";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{day.toString(),day.toString()})) {
            while(c.moveToNext()) {
                Task t=new Task(); t.id=c.getLong(0); t.title=c.getString(1); t.kind=c.getString(2);
                t.start=LocalDate.parse(c.getString(3)); t.end=LocalDate.parse(c.getString(4));
                t.achieved=c.getInt(5)!=0; t.period=c.getInt(6); t.times=c.getString(7); t.done=c.getInt(8)!=0;
                t.sent=c.isNull(9)?Collections.emptySet():new HashSet<>(Arrays.asList(c.getString(9).split(",")));
                t.count=c.getInt(10); t.unit=c.getString(11);
                rows.add(t);
            }
        }
        Map<Long,Task> segmented=new HashMap<>();
        for(Task task:rows) if(Part.segmented(task.kind)) segmented.put(task.id,task);
        if(!segmented.isEmpty()) {
            String points="SELECT p.*,d.part IS NOT NULL FROM part p JOIN task t ON t.id=p.task LEFT JOIN part_done d ON d.part=p.id AND d.scope=CASE WHEN t.kind='life' THEN min(?,t.end) ELSE '*' END ORDER BY p.task,p.pos";
            try(Cursor c=getReadableDatabase().rawQuery(points,new String[]{day.toString()})){
                while(c.moveToNext()){
                    Task task=segmented.get(c.getLong(1));
                    Part part=new Part();
                    part.id=c.getLong(0); part.title=c.getString(3); part.amount=c.getString(4);
                    part.date=c.getString(5); part.time=c.getString(6); part.done=c.getInt(7)!=0;
                    task.parts.add(part);
                }
            }
            for(Task task:segmented.values()){
                boolean complete=!task.parts.isEmpty();
                for(Part part:task.parts) complete &= part.done;
                if(task.kind.equals("life")) task.done=complete;
                else task.achieved=complete;
            }
        }
        return rows;
    }
    long save(long id,String title,String kind,LocalDate start,LocalDate end,int period,String times,String unit,List<Part> parts) {
        ContentValues v=new ContentValues(); v.put("title",title); v.put("kind",kind); v.put("start",start.toString()); v.put("end",end.toString());
        v.put("period",period); v.put("times",times); v.put("unit",unit);
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            if(id==0) id=db.insertOrThrow("task",null,v);
            else {
                db.update("task",v,"id=?",new String[]{Long.toString(id)});
                db.delete("done","task=? AND (day<? OR day>?)",new String[]{Long.toString(id),start.toString(),end.toString()});
            }
            if(Part.segmented(kind)) saveParts(db,id,parts);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        return id;
    }
    private void saveParts(SQLiteDatabase db,long task,List<Part> parts) {
        Set<Long> previous=new HashSet<>();
        try(Cursor c=db.rawQuery("SELECT id FROM part WHERE task=?",new String[]{String.valueOf(task)})){
            while(c.moveToNext()) previous.add(c.getLong(0));
        }
        for(int i=0;i<parts.size();i++) {
            Part part=parts.get(i);
            ContentValues v=new ContentValues();
            v.put("task",task); v.put("pos",i); v.put("title",part.title);
            v.put("amount",part.amount); v.put("date",part.date); v.put("time",part.time);
            if(part.id==0) db.insertOrThrow("part",null,v);
            else {
                if(!previous.remove(part.id)) throw new IllegalArgumentException("分段已更改，请重新打开");
                db.update("part",v,"id=?",new String[]{String.valueOf(part.id)});
            }
        }
        for(long id:previous) db.delete("part","id=?",new String[]{String.valueOf(id)});
    }
    void markPart(long id, String scope, boolean value) {
        SQLiteDatabase db=getWritableDatabase();
        if(value) db.execSQL("INSERT OR IGNORE INTO part_done VALUES(?,?)",new Object[]{id,scope});
        else db.delete("part_done","part=? AND scope=?",new String[]{String.valueOf(id),scope});
    }
    void sent(long id,LocalDate day,String slot) {
        getWritableDatabase().execSQL("INSERT OR IGNORE INTO sent VALUES(?,?,?)",new Object[]{id,day.toString(),slot});
    }
    void markDone(long id,LocalDate day,boolean value) {
        SQLiteDatabase db=getWritableDatabase();
        if(value) db.execSQL("INSERT OR IGNORE INTO done(task,day) VALUES(?,?)",new Object[]{id,day.toString()});
        else db.delete("done","task=? AND day=?",new String[]{Long.toString(id),day.toString()});
    }
    void achieve(long id,boolean yes) { getWritableDatabase().execSQL("UPDATE task SET achieved=? WHERE id=?",new Object[]{yes?1:0,id}); }
    void remove(long id) { getWritableDatabase().delete("task","id=?",new String[]{Long.toString(id)}); }
    void removeExpired(LocalDate cutoff){
        getWritableDatabase().delete("task","end<?",new String[]{cutoff.toString()});
    }
}
