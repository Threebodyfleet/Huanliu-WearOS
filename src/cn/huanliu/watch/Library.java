package cn.huanliu.watch;

import java.util.*;

/** Pure rules for individual profile selections. Only indices go into preferences. */
final class Library {
    static final int LIMIT = 6;

    static int first(boolean[] occupied, boolean desired) {
        for (int i = 0; i < occupied.length; i++) {
            if (occupied[i] == desired) return i;
        }
        return -1;
    }

    static String key(int slot, String key) {
        if (slot < 0 || slot >= LIMIT) throw new IllegalArgumentException("profile");
        // Slot zero keeps the original 1.0 preference keys and encrypted file.
        return slot == 0 ? key : "profile." + slot + "." + key;
    }

    static int translate(List<String> previous, int old, List<String> current) {
        if (old < 0 || old >= previous.size()) return -1;
        return current.indexOf(previous.get(old));
    }

    static Set<String> remap(List<String> previous, Set<String> indices, List<String> current) {
        Set<String> out = new HashSet<>();
        for (String s : indices) {
            try {
                int next = translate(previous, Integer.parseInt(s), current);
                if (next >= 0) out.add(Integer.toString(next));
            } catch (NumberFormatException ignored) { }
        }
        return out;
    }

    static List<String> filter(List<String> names, Set<String> favs, String search, boolean onlyStars) {
        String query = search.trim().toLowerCase(Locale.ROOT);
        List<String> top = new ArrayList<>(), rest = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            if (!name.toLowerCase(Locale.ROOT).contains(query)) continue;
            if (favs.contains(Integer.toString(i))) top.add(name);
            else if (!onlyStars) rest.add(name);
        }
        top.addAll(rest);
        return top;
    }

    static String label(String input) {
        String name = input.replaceAll("[\\p{Cc}\\p{Cf}]", "").trim();
        int length = name.codePointCount(0, name.length());
        if (length == 0 || length > 16) throw new IllegalArgumentException("请输入 1 至 16 个字");
        return name;
    }

    static String left(long deadline, long now) {
        if (deadline <= 0) return "未设置";
        if (now >= deadline) return "即将停止";
        return ((deadline - now + 59999L) / 60000L) + " 分钟后";
    }

    static String traffic(long bytes) {
        if (bytes < 0) return "—";
        if (bytes < 1024) return bytes + " B";
        String[] units = {"KiB", "MiB", "GiB", "TiB"};
        double value = bytes / 1024d;
        int i = 0;
        while (value >= 1024 && i < units.length - 1) { value /= 1024; i++; }
        return String.format(Locale.ROOT, "%.1f %s", value, units[i]);
    }
}
