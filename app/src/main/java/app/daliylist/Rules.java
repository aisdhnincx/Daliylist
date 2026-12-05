package app.daliylist;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

final class Rules {
    static LocalDate end(String kind, LocalDate start, LocalDate requested) {
        if ("habit".equals(kind)) return start.plusDays(20);
        if (requested.isBefore(start)) throw new IllegalArgumentException("结束日期不能早于开始日期");
        return requested;
    }
    static boolean active(LocalDate start, LocalDate end, LocalDate day) {
        return !day.isBefore(start) && !day.isAfter(end);
    }
    static String stage(LocalDate start, LocalDate end, LocalDate day) {
        ArrayList<String> stages = new ArrayList<>();
        if (day.equals(start)) stages.add("早期");
        if (day.equals(start.plusDays(ChronoUnit.DAYS.between(start, end) / 2))) stages.add("中期");
        if (day.equals(end)) stages.add("晚期");
        return String.join("、", stages);
    }
    // Zero means daily from the start date. A positive period starts one period later.
    static LocalDate occurrence(String kind, LocalDate start, LocalDate end, int period, LocalDate from) {
        LocalDate candidate = from.isBefore(start) ? start : from;
        if ("wish".equals(kind)) {
            LocalDate middle = start.plusDays(ChronoUnit.DAYS.between(start, end) / 2);
            if (candidate.isAfter(start)) candidate = candidate.isAfter(middle) ? end : middle;
            if (candidate.isBefore(from)) return null;
        } else if (period > 0) {
            long elapsed = ChronoUnit.DAYS.between(start, candidate);
            long cycles = Math.max(1, (elapsed + period - 1) / period);
            candidate = start.plusDays(cycles * period);
        }
        return candidate.isAfter(end) ? null : candidate;
    }
    static List<LocalTime> times(String raw, int period) {
        String[] fields = raw.split(",", -1);
        if (fields.length > 3) throw new IllegalArgumentException("每项最多 3 个提醒时间");
        SortedSet<LocalTime> sorted = new TreeSet<>();
        for (String field : fields) {
            if (!field.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9]") || !sorted.add(LocalTime.parse(field)))
                throw new IllegalArgumentException("请设置有效且不同的提醒时间");
        }
        if (period > 0 && !sorted.contains(LocalTime.of(9, 0)))
            throw new IllegalArgumentException("间隔任务须包含 09:00 加入提醒");
        return new ArrayList<>(sorted);
    }
    static boolean arrival(int period, LocalTime time) {
        return period > 0 && time.equals(LocalTime.of(9, 0));
    }
}
