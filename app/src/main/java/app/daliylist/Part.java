package app.daliylist;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import org.json.*;

final class Part {
    long id;
    String title, amount, date, time;
    boolean done;

    static boolean segmented(String kind) {
        return "life".equals(kind) || "big".equals(kind) || "wishParts".equals(kind);
    }

    static List<Part> parse(String raw,String kind,LocalDate start,LocalDate end) throws JSONException {
        List<Part> result=new ArrayList<>();
        if(!segmented(kind)) return result;
        JSONArray rows=new JSONArray(raw);
        if(rows.length()==0) throw new IllegalArgumentException("至少要有一个分段点");
        Set<Long> existing=new HashSet<>();
        for(int i=0;i<rows.length();i++) {
            JSONObject row=rows.getJSONObject(i);
            Part p=new Part();
            p.id=row.getLong("id");
            if(p.id<0 || (p.id>0 && !existing.add(p.id))) throw new IllegalArgumentException("分段标识有误");
            p.title=row.optString("title").trim();
            String quantity=row.getString("amount");
            if(!quantity.matches("[0-9]+(?:[.][0-9]+)?") || new BigDecimal(quantity).signum()<=0)
                throw new IllegalArgumentException("每段的完成量必须大于零");
            p.amount=new BigDecimal(quantity).stripTrailingZeros().toPlainString();
            p.date=row.getString("date"); p.time=row.getString("time");
            if("life".equals(kind)) p.date="";
            if(!p.date.isEmpty() && !Rules.active(start,end,LocalDate.parse(p.date)))
                throw new IllegalArgumentException("分段提醒日期超出清单范围");
            if("life".equals(kind) || !p.date.isEmpty() || !p.time.isEmpty()) {
                if(!p.time.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9]"))
                    throw new IllegalArgumentException("请为分段选择提醒时间");
            }
            result.add(p);
        }
        return result;
    }

    JSONObject json() throws JSONException {
        return new JSONObject().put("id",id).put("title",title).put("amount",amount)
            .put("date",date).put("time",time).put("done",done);
    }
}
