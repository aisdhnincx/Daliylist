package app.daliylist;

import java.time.*;

public class RulesTest {
    static void equal(Object actual,Object expected){
        if(!expected.equals(actual))throw new AssertionError("Expected "+expected+", got "+actual);
    }
    public static void main(String[] args){
        LocalDate a=LocalDate.parse("2026-01-01"), b=LocalDate.parse("2027-02-01");
        equal(Rules.active(a,b,a),true); equal(Rules.active(a,b,b),true);
        equal(Rules.active(a,b,a.minusDays(1)),false); equal(Rules.active(a,b,b.plusDays(1)),false);
        equal(Rules.end("habit",LocalDate.parse("2028-02-10"),a),LocalDate.parse("2028-03-01"));
        equal(Rules.end("daily",a,b),b);
        try{Rules.end("daily",b,a);throw new AssertionError();}catch(IllegalArgumentException expected){}
        equal(Rules.stage(a,a,a),"早期、中期、晚期"); equal(Rules.stage(a,a.plusDays(1),a),"早期、中期");
        equal(Rules.stage(a,a.plusDays(5),a.plusDays(2)),"中期");
        equal(Rules.stage(a,b,a),"早期"); equal(Rules.stage(a,b,b),"晚期");
        equal(Rules.stage(a,b,a.plusDays(1)),"");
        equal(Rules.occurrence("daily",a,b,3,a),a.plusDays(3));
        equal(Rules.occurrence("daily",a,b,3,a.plusDays(2)),a.plusDays(3));
        equal(Rules.occurrence("daily",a,b,3,a.plusDays(3)),a.plusDays(3));
        equal(Rules.occurrence("daily",a,b,3,a.plusDays(4)),a.plusDays(6));
        equal(Rules.occurrence("daily",a,b,1,a),a.plusDays(1));
        equal(Rules.occurrence("daily",a,b,0,a),a);
        equal(Rules.occurrence("daily",a,a.plusDays(6),3,a.plusDays(6)),a.plusDays(6));
        if(Rules.occurrence("daily",a,a.plusDays(5),3,a.plusDays(4))!=null) throw new AssertionError();
        equal(Rules.occurrence("wish",a,a.plusDays(6),0,a.plusDays(1)),a.plusDays(3));
        equal(Rules.occurrence("wish",a,a.plusDays(6),0,a.plusDays(4)),a.plusDays(6));
        if(Rules.occurrence("wish",a,b,0,b.plusDays(1))!=null)throw new AssertionError();
        equal(Rules.times("22:00,09:00,14:30",3).toString(),"[09:00, 14:30, 22:00]");
        equal(Rules.arrival(3,LocalTime.of(9,0)),true);
        equal(Rules.arrival(0,LocalTime.of(9,0)),false);
        for(String invalid:new String[]{"","24:00","09:00,09:00","08:00,09:00,10:00,11:00","22:00"}) {
            try { Rules.times(invalid,3);throw new AssertionError(invalid); } catch(IllegalArgumentException expected) {}
        }
        System.out.println("Date, recurrence, wish stage and reminder slot tests passed");
    }
}
