package cn.huanliu.watch;

import java.util.*;
import static cn.huanliu.watch.Smoke.require;

public final class LibraryTest {
    public static void main(String[] args) throws Exception {
        List<String> before = Arrays.asList("North", "线路二", "New York", "West");
        List<String> after = Arrays.asList("West", "线路二", "North", "Tokyo");
        Set<String> picked = Set.of("2","0","3");
        require(Library.translate(before, 0, after)==2,"subscription reorder preserves selection");
        require(Library.translate(before, 2, after)==-1,"removed node is reported");
        require(Library.remap(before,picked,after).equals(Set.of("0","2")),"remap favourites by name");
        require(Library.remap(before,Set.of("-1","100","bogus"),after).isEmpty(),"invalid favourites ignored");
        require(Library.filter(before,picked,"  nEw  ",false).equals(List.of("New York")),"search ignores case and spaces");
        require(Library.filter(before,picked,"线路",false).equals(List.of("线路二")),"Unicode search");
        require(Library.filter(before,picked,"",false).get(3).equals("线路二"),"favourites come first");
        require(Library.filter(before,picked,"线路",true).isEmpty(),"favourites-only filter");
        require(Library.label("  家里  ").equals("家里"),"label trim");
        try { Library.label("  ");throw new AssertionError("blank"); }catch(IllegalArgumentException expected){}
        try { Library.label("12345678901234567");throw new AssertionError("long"); }catch(IllegalArgumentException expected){}
        require(Library.first(new boolean[]{true,false,true},false)==1,"first unused profile");
        require(Library.first(new boolean[]{true,true},false)==-1,"full library");
        require(Library.key(0,"rule").equals("rule")&&Library.key(0,"watch.bin").equals("watch.bin"),"1.0 compatibility");
        require(!Library.key(0,"stars").equals(Library.key(1,"stars")),"per-profile preference isolation");
        require(Library.left(61000,999).startsWith("2 ")&&Library.left(61000,1000).startsWith("1 "),"countdown boundaries");
        require(Library.traffic(1536L).equals("1.5 KiB")&&Library.traffic(1L<<30).equals("1.0 GiB"),"binary traffic units");
        try { Profile.secure("http://example.org/");throw new AssertionError("cleartext"); }catch(Profile.Problem expected){}
        try { Profile.secure("https://someone@example.org/");throw new AssertionError("credentials"); }catch(Profile.Problem expected){}
        byte[] input = ("proxies:\n  - {name: One, server: 127.0.0.1, type: http, port: 10080}\n"+
          "  - {name: One, server: 127.0.0.1, type: http, port: 10081}\nrule-providers: {}\n"+
          "rules: ['MATCH,One']\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Profile p=Profile.parse(input,false);
        require(p.names.size()==1&&p.skipped==1&&p.rules.isEmpty(),"duplicates and unsupported external rules");
    }
}
