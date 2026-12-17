package cn.huanliu.watch;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.net.*;
import org.snakeyaml.engine.v2.api.*;
import org.snakeyaml.engine.v2.schema.CoreSchema;
import org.snakeyaml.engine.v2.common.FlowStyle;

/** Parse as data only. Never execute or expose a remote profile as a core configuration. */
@SuppressWarnings("unchecked")
public final class Profile {
    public static final int PORT=17890, MAX=2*1024*1024;
    public static final String GROUP="WatchLink";
    final List<Map<String,Object>> nodes=new ArrayList<>();
    final List<String> names=new ArrayList<>();
    final List<Map<String,Object>> groups=new ArrayList<>();
    final List<String> rules=new ArrayList<>();
    final List<String> selectors=new ArrayList<>();
    int skipped;
    private static final Set<String> TYPES = new HashSet<>(Arrays.asList(
        "http","socks5","ss","ssr","vmess","vless","trojan","snell","hysteria","hysteria2",
        "tuic","anytls","wireguard","mieru","sudoku","trusttunnel","masque"));
    static final class Problem extends IOException { Problem(String s){super(s);} }
    private static Map<String,Object> map(Object... pairs) {
        Map<String,Object> m=new LinkedHashMap<>();
        for(int i=0;i<pairs.length;i+=2)m.put((String)pairs[i],pairs[i+1]);
        return m;
    }
    public static byte[] read(InputStream in) throws IOException {
        try(InputStream src=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192]; int n;
            while((n=src.read(b))!=-1){
                if(n+out.size()>MAX)throw new Problem("配置超过 2 MB");
                out.write(b,0,n);
            }
            return out.toByteArray();
        }
    }
    static URL address(String input) throws Problem {
        try {
            String raw=input.trim();
            if(raw.length()>8192||raw.indexOf('\\')>=0)throw new IllegalArgumentException();
            URI uri=new URI(raw);
            String scheme=uri.getScheme();
            if(!("https".equalsIgnoreCase(scheme)||"http".equalsIgnoreCase(scheme))
                    ||uri.getHost()==null||uri.getRawUserInfo()!=null||uri.getPort()>65535||uri.getPort()==0)
                throw new IllegalArgumentException();
            return uri.toURL();
        }catch(Exception ex){throw new Problem("请填写有效的 HTTP 或 HTTPS 链接，不要在主机名前填写账号密码");}
    }
    static URL secure(String u) throws Problem {
        URL url=address(u);
        if(!"https".equalsIgnoreCase(url.getProtocol()))throw new Problem("远程节点提供方需使用 HTTPS");
        return url;
    }
    static URL redirect(URL from,String location) throws IOException {
        URL next=address(new URL(from,location).toExternalForm());
        if("http".equalsIgnoreCase(next.getProtocol())){
            if(!"http".equalsIgnoreCase(from.getProtocol()))throw new Problem("已阻止 HTTPS 降级到 HTTP");
            if(!from.getHost().equalsIgnoreCase(next.getHost())||
                    (from.getPort()<0?80:from.getPort())!=(next.getPort()<0?80:next.getPort()))
                throw new Problem("HTTP 不能跳转到其他主机或端口");
        }
        return next;
    }
    static byte[] download(String addr,boolean confirmedHttp) throws IOException {
        URL url=confirmedHttp?address(addr):secure(addr);
        for(int i=0;i<=3;i++){
            HttpURLConnection c=(HttpURLConnection)url.openConnection(Proxy.NO_PROXY);
            try {
                c.setConnectTimeout(9500);c.setReadTimeout(12000);
                c.setRequestProperty("User-Agent","Clash.Meta/1.19.35");
                c.setRequestProperty("Accept","application/yaml,text/yaml,text/plain,*/*");
                c.setUseCaches(false);c.setInstanceFollowRedirects(false);
                int code=c.getResponseCode();
                if((code==301||code==302||code==303||code==307||code==308)&&c.getHeaderField("Location")!=null){
                    url=redirect(url,c.getHeaderField("Location"));continue;
                }
                if(code!=200)throw new Problem("订阅服务器返回 "+code);
                if(c.getContentLengthLong()>MAX)throw new Problem("配置超过 2 MB");
                return read(c.getInputStream());
            }finally{c.disconnect();}
        }
        throw new Problem("订阅跳转次数过多");
    }
    // Bound expansion even for valid aliases. Reject unusual scalar objects and file references.
    static void checkTree(Object value,int depth,int[] budget) throws Problem {
        if(depth>27||--budget[0]<0)throw new Problem("配置嵌套过深或过大");
        if(value instanceof Map){
            for(Map.Entry<?,?> e:((Map<?,?>)value).entrySet()){
                if(!(e.getKey() instanceof String))throw new Problem("请使用文本格式的配置项名称");
                checkTree(e.getKey(),depth+1,budget);checkTree(e.getValue(),depth+1,budget);
            }
        }else if(value instanceof List){
            for(Object obj:(List<?>)value)checkTree(obj,depth+1,budget);
        }else if(value instanceof String){
            if((budget[1]-=((String)value).length())<0)throw new Problem("展开后的配置过大");
        }else if(value!=null&&!(value instanceof Number)&&!(value instanceof Boolean))throw new Problem("配置包含不支持的对象");
    }
    static Map<String,Object> load(byte[] raw) throws IOException {
        if(raw.length>MAX)throw new Problem("配置超过 2 MB");
        try{
            LoadSettings settings=LoadSettings.builder().setSchema(new CoreSchema()).setAllowDuplicateKeys(false)
                .setMaxAliasesForCollections(160).setAllowRecursiveKeys(false).setCodePointLimit(MAX).build();
            Object root=new Load(settings).loadFromString(new String(raw,StandardCharsets.UTF_8));
            if(!(root instanceof Map))throw new Problem("需要 Clash YAML 配置");
            checkTree(root,0,new int[]{145000,MAX*2});
            return (Map<String,Object>)root;
        } catch(StackOverflowError | RuntimeException bad){ throw new Problem("YAML 格式有误或嵌套过深"); }
    }
    static List<?> list(Object v){return v instanceof List?(List<?>)v:Collections.emptyList();}
    static String str(Object v){return v instanceof String?(String)v:"";}
    static Map<String,Object> expand(Object obj){
        Map<String,Object> m=new LinkedHashMap<>();
        if(obj instanceof Map){
            Object shared=((Map<?,?>)obj).get("<<");
            if(shared instanceof Map)m.putAll((Map<String,Object>)shared);
            m.putAll((Map<String,Object>)obj);
            m.remove("<<");
        }
        return m;
    }
    private void addNodes(Object values) throws Problem {
        for(Object obj:list(values)){
            Map<String,Object> m=expand(obj);
            String name=str(m.get("name")), type=str(m.get("type")).toLowerCase(Locale.ROOT);
            if(name.isEmpty()||name.length()>200||name.contains("\n")||name.contains("\r")||
                Arrays.asList(GROUP,"DIRECT","REJECT","GLOBAL","PASS","COMPATIBLE","REJECT-DROP").contains(name)
                ||names.contains(name)||!TYPES.contains(type)||str(m.get("server")).trim().isEmpty()){
                skipped++; continue;
            }
            if(names.size()>=1000)throw new Problem("请精简到 1000 个节点以内");
            m.remove("interface-name");m.remove("routing-mark");m.remove("ip-version-override");
            m.put("type",type);nodes.add(m);names.add(name);
        }
    }
    private boolean localRules(Map<String,Object> root){
        if(list(root.get("rules")).isEmpty()||root.containsKey("proxy-providers")||
            root.containsKey("rule-providers")||root.containsKey("sub-rules"))return false;
        for(Object o:list(root.get("proxy-groups"))){
            Map<String,Object> g=expand(o);
            String type=str(g.get("type")), name=str(g.get("name"));
            if(name.isEmpty()||g.containsKey("use")||!Arrays.asList("select","url-test","fallback","load-balance").contains(type))return false;
            if(type.equals("select"))selectors.add(name);
            else{
                g.put("lazy",true);g.put("interval",900);
                if(!str(g.get("url")).startsWith("https://"))g.put("url","https://example.com/");
            }
            g.remove("icon");g.remove("interface-name");g.remove("routing-mark");
            groups.add(g);
        }
        for(Object o:list(root.get("rules"))){
            String r=str(o);
            if(r.isEmpty()||r.matches("(?i).*(RULE-SET|IP-ASN|SUB-RULE|PROCESS-NAME|PROCESS-PATH|SCRIPT|GEOSITE:|GEOIP:).*"))return false;
            rules.add(r);
        }
        return !rules.isEmpty();
    }
    public static Profile parse(byte[] raw,boolean providers) throws IOException {
        Map<String,Object> root=load(raw);Profile p=new Profile();
        p.addNodes(root.get("proxies"));
        if(p.names.isEmpty() && root.get("proxy-providers") instanceof Map){
            int count=0, total=0;
            for(Object src:((Map<?,?>)root.get("proxy-providers")).values()){
                if(++count>6)throw new Problem("最多支持 6 个节点提供方");
                Map<String,Object> provider=expand(src);
                if("inline".equals(provider.get("type")))p.addNodes(provider.get("payload"));
                if("http".equals(provider.get("type"))&&providers){
                    byte[] payload=download(str(provider.get("url")),false);
                    if((total+=payload.length)>MAX)throw new Problem("节点文件合计超过 2 MB");
                    p.addNodes(load(payload).get("proxies"));
                }
            }
        }
        if(p.names.isEmpty())throw new Problem("未找到可用节点，请检查 proxies 列表");
        if(!p.localRules(root)){
            p.groups.clear();p.rules.clear();p.selectors.clear();
        }
        return p;
    }
    static byte[] dump(Object obj) throws IOException {
        DumpSettings s=DumpSettings.builder().setDefaultFlowStyle(FlowStyle.BLOCK)
            .setSchema(new CoreSchema()).setWidth(4096).build();
        byte[] b=new Dump(s).dumpToString(obj).getBytes(StandardCharsets.UTF_8);
        if(b.length>MAX)throw new Problem("生成的配置超过 2 MB");
        return b;
    }
    byte[] stored() throws IOException{
        Map<String,Object> data=map("proxies",nodes);
        if(!rules.isEmpty()){data.put("proxy-groups",groups);data.put("rules",rules);}
        return dump(data);
    }
    public byte[] render(int selected,boolean original,int port,int api,String secret,List<String> dns) throws IOException {
        boolean byRule=original&&!rules.isEmpty();
        List<String> sorted=new ArrayList<>(names);
        if(selected>0&&selected<sorted.size())sorted.add(0,sorted.remove(selected));
        Map<String,Object> root=map("mixed-port",port,"mode","rule","ipv6",true,
            "allow-lan",false,"bind-address","127.0.0.1","log-level","warning",
            "find-process-mode","off","geo-auto-update",false,"profile",map("store-selected",false,"store-fake-ip",false),
            "external-controller","127.0.0.1:"+api,"secret",secret,
            "proxies",nodes,
            "proxy-groups",byRule?groups:Collections.singletonList(map("name",GROUP,"type","select","proxies",sorted)),
            "rules",byRule?rules:Collections.singletonList("MATCH,"+GROUP));
        if(!dns.isEmpty())root.put("dns",map("enable",true,"ipv6",true,"enhanced-mode","redir-host",
            "nameserver",dns,"default-nameserver",dns,"proxy-server-nameserver",dns,
            "fallback-filter",map("geoip",false)));
        return dump(root);
    }
}
