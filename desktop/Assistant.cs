using System;
using System.IO;
using System.Windows.Forms;
using System.Drawing;
using System.Net;
using System.IO.Compression;
using System.Text;
using System.Diagnostics;
using System.Threading.Tasks;
namespace Huanliu {
    public class Assistant:Form{
        static readonly Color Teal=Color.FromArgb(0,113,97), Ink=Color.FromArgb(26,43,48),Muted=Color.FromArgb(69,96,102), Light=Color.FromArgb(231,243,241);
        readonly WatchTool tool=new WatchTool();
        readonly string folder=AppDomain.CurrentDomain.BaseDirectory;
        Label status,found;
        TextBox pairing,pairPin,addr,pin,url;
        Panel content;
        bool running;
        [STAThread]
        public static void Main(){
            Application.EnableVisualStyles();Application.SetCompatibleTextRenderingDefault(false);
            Application.Run(new Assistant());
        }
        Label TextAt(string s,int x,int y,int w,int h,float size,Color color,bool bold=false){
            var a=new Label(){Text=s,Location=new Point(x,y),Size=new Size(w,h),ForeColor=color,
                Font=new Font("Microsoft YaHei UI",size,bold?FontStyle.Bold:FontStyle.Regular),TextAlign=ContentAlignment.MiddleLeft,UseMnemonic=false};
            content.Controls.Add(a);return a;
        }
        TextBox Entry(int x,int y,int w,bool hide=false){
            var t=new TextBox(){Location=new Point(x,y),Size=new Size(w,28),UseSystemPasswordChar=hide,Font=new Font("Microsoft YaHei UI",11),ForeColor=Ink};
            content.Controls.Add(t);return t;
        }
        Button Btn(string s,int x,int y,int w,Action a,bool accent=false){
            var b=new Button(){Text=s,Location=new Point(x,y),Size=new Size(w,34),FlatStyle=FlatStyle.Flat,
                BackColor=accent?Teal:Light,ForeColor=accent?Color.White:Teal,Cursor=Cursors.Hand,Font=new Font("Microsoft YaHei UI",9,FontStyle.Bold)};
            b.FlatAppearance.BorderSize=0;b.Click+=(sender,e)=>a();content.Controls.Add(b);return b;
        }
        void Tell(string s,bool error=false){status.Text=s;status.ForeColor=error?Color.FromArgb(173,62,43):Ink;}
        bool Ask(string s){return MessageBox.Show(this,s,"环流 · 请确认",MessageBoxButtons.OKCancel,MessageBoxIcon.Information,MessageBoxDefaultButton.Button2)==DialogResult.OK;}
        async void Work(string pending,Func<string> action) {
            if(running)return;
            running=true;content.Enabled=false;UseWaitCursor=true;Tell(pending);Refresh();
            try{Tell(await Task.Run(action));}
            catch(Exception e){Tell(e.Message,true);}
            finally{running=false;content.Enabled=true;UseWaitCursor=false;UpdateAdb();}
        }
        void UpdateAdb(){
            found.Text=File.Exists(tool.adb)?"ADB  已就绪":"ADB  尚未选择";
            found.ForeColor=File.Exists(tool.adb)?Teal:Muted;
        }
        string Approved(string dir){
            try{
                string f=Path.GetFullPath(Path.Combine(dir,"adb.exe"));
                if(WatchTool.Digest(f)=="bae5ce98846b19caa74a34900850caa8b21d01976932b2ad83baeb5de5651aee"
                    &&WatchTool.Digest(Path.Combine(dir,"AdbWinApi.dll"))=="ed20abfb8b423029a2278d3947c1a1235774afd1b0e0e08405591e6f1d237a49"
                    &&WatchTool.Digest(Path.Combine(dir,"AdbWinUsbApi.dll"))=="ac658211ac7991ce581f4f2efff86358abdca8eb1bc0f38d7686cbf4215f7c1f")return f;
            }catch{}
            return null;
        }
        void SelectAdb(){
            using(var dlg=new OpenFileDialog(){Title="选择从 Android 官方获取的 adb.exe",Filter="Android 调试桥|adb.exe"}){
                if(dlg.ShowDialog()!=DialogResult.OK)return;
                tool.adb=dlg.FileName;tool.endpoint=null;UpdateAdb();Tell("已选择 ADB。请打开手表的无线调试。");
            }
        }
        void DownloadAdb(){
            if(!Ask("将从 Google 下载约 8 MB 的 Android SDK Platform-Tools 37.0.3，校验后解压到助手旁的 platform-tools 文件夹。请先阅读 Android SDK 许可条款，同意后再点击确定。"))return;
            Work("正在从 Google 获取平台工具…",()=>{
                string dst=Path.Combine(folder,"platform-tools");
                if(Directory.Exists(dst))throw new Exception("已有 platform-tools 文件夹，请手动选择其中的 adb.exe");
                string tmp=Path.Combine(folder,"sdk-"+Guid.NewGuid().ToString("N")+".zip");
                try{
                    ServicePointManager.SecurityProtocol=SecurityProtocolType.Tls12;
                    using(var w=new WebClient())
                        w.DownloadFile("https://dl.google.com/android/repository/platform-tools_r37.0.3-win.zip",tmp);
                    if(WatchTool.Digest(tmp)!="89d108360a3bf2924d3bea837239edaccc22fd6ff5befd3787c4348a9fe4f09d")
                        throw new Exception("工具包版本或校验值不符，请在 Android 官方网站下载并手动选择。");
                    ZipFile.ExtractToDirectory(tmp,folder);tool.adb=Approved(dst);
                    if(tool.adb==null)throw new Exception("工具校验失败");
                    return "ADB 已就绪，现在可以配对手表。";
                }finally{if(File.Exists(tmp))File.Delete(tmp);}
            });
        }
        void SendFile(){
            using(var d=new OpenFileDialog(){Filter="Clash 配置|*.yaml;*.yml;*.txt;*.json|所有文件|*.*",Title="选择你信任的 Clash 配置"}){
                if(d.ShowDialog()!=DialogResult.OK)return;
                string file=d.FileName,code=pin.Text.Trim();pin.Clear();
                Work("正在向手表传入配置…",()=>{
                    if(new FileInfo(file).Length>2097152)throw new Exception("文件不能大于 2 MB");
                    return tool.Send(code,File.ReadAllBytes(file),false);
                });
            }
        }
        void SendUrl(){
            string s=url.Text.Trim(),code=pin.Text.Trim();Uri u;
            if(!Uri.TryCreate(s,UriKind.Absolute,out u)||(u.Scheme!="https"&&u.Scheme!="http")||
                string.IsNullOrEmpty(u.Host)||!string.IsNullOrEmpty(u.UserInfo)||s.Contains("\\")){
                Tell("请输入不含用户名或密码的 HTTP 或 HTTPS 链接。",true);return;
            }
            if(u.Scheme=="http"&&!Ask("HTTP 会以明文传输订阅链接和节点，网络中的他人可能读取或篡改内容。请仅在可信网络中使用。传入后，还需在手表上确认下载。继续传入吗？"))return;
            url.Clear();pin.Clear();byte[] data=Encoding.UTF8.GetBytes(s);
            Work("正在传入，手表将直接访问订阅服务器…",()=>tool.Send(code,data,true));
        }
        public Assistant(){
            Text="环流  ·  手表助手";Font=new Font("Microsoft YaHei UI",9);
            AutoScaleMode=AutoScaleMode.Dpi;AutoScaleDimensions=new SizeF(96,96);AutoScroll=true;
            ClientSize=new Size(590,697);MinimumSize=new Size(500,470);
            StartPosition=FormStartPosition.CenterScreen;MaximizeBox=false;BackColor=Color.White;
            content=new Panel(){Location=new Point(0,0),Size=new Size(580,692),BackColor=Color.White};Controls.Add(content);
            TextAt("环流  /  手表助手",24,14,286,37,17,Ink,true);
            found=TextAt("",381,18,181,30,10,Teal,true);
            TextAt("先将电脑和手表连到同一 Wi-Fi。已有 ADB 时可直接选择。",25,52,540,24,9,Muted);
            Btn("选择 adb.exe",26,83,142,SelectAdb);
            Btn("获取平台工具",178,83,142,DownloadAdb);
            Btn("许可条款与官方下载",330,83,226,()=>Process.Start("https://developer.android.com/tools/releases/platform-tools?hl=zh-cn"));
            TextAt("01    配对与安装",25,128,400,30,12,Ink,true);
            TextAt("首次配对用「配对新设备」里的地址和配对码。已经配对可跳过第一行。",26,159,534,23,9,Muted);
            TextAt("配对地址",25,189,71,30,9,Ink);pairing=Entry(103,190,201);
            TextAt("配对码",313,189,54,30,9,Ink);pairPin=Entry(370,190,86,true);pairPin.MaxLength=6;
            Btn("配对",466,186,90,()=>{
                string t=pairing.Text,k=pairPin.Text.Trim();pairPin.Clear();
                Work("正在配对…",()=>tool.Pair(t,k));
            });
            TextAt("连接地址",25,233,71,30,9,Ink);addr=Entry(103,234,201);
            addr.TextChanged+=(s,e)=>{tool.endpoint=null;};
            Btn("连接",314,230,88,()=>{
                string t=addr.Text;Work("正在确认手表与架构…",()=>tool.Connect(t));
            });
            Btn("安装并打开",412,230,144,()=>Work("正在安装，可能需要约一分钟…",()=>tool.Install(Path.Combine(folder,WatchTool.ApkName))),true);
            TextAt("连接地址取自无线调试主页面，格式为 IP:端口。两个端口通常不同。",26,269,535,28,9,Muted);
            TextAt("02    传入配置",25,308,360,30,12,Ink,true);
            TextAt("在导入配置或添加新配置时选「电脑传入」，再填入手表显示的接收码。",26,339,535,23,9,Muted);
            TextAt("接收码",25,371,71,30,9,Ink);pin=Entry(103,372,100,true);pin.MaxLength=6;
            Btn("选择并传入 YAML 文件",214,368,342,SendFile,true);
            TextAt("或订阅",25,416,71,30,9,Ink);url=Entry(103,417,298,true);
            Btn("传入订阅链接",412,413,144,SendUrl);
            TextAt("03    系统代理  ·  可选",25,467,440,30,12,Ink,true);
            TextAt("仅在已连接个人手表时使用。授权后仍需在手表端手动开启。",26,497,530,25,9,Muted);
            Btn("授权系统代理",26,532,169,()=>{
                if(Ask("WRITE_SECURE_SETTINGS 是范围较广的系统设置权限。环流只用它管理本机 HTTP 代理。强行停止或卸载前未关闭代理可能断网。仅对你有权管理的个人手表授权，继续吗？"))
                    Work("正在核对 APK 并授权…",()=>tool.Authorize(true));
            });
            Btn("撤销授权",205,532,150,()=>{
                if(Ask("请先停止环流。撤销权限可能会结束应用进程。"))Work("正在撤销…",()=>tool.Authorize(false));
            });
            Btn("恢复网络设置",365,532,191,()=>{
                if(Ask("只清除指向 127.0.0.1:17890 的系统代理。请确认这是环流留下的设置。"))Work("正在检查代理…",tool.Recover);
            });
            status=TextAt("",26,585,530,76,10,Ink,true);status.BackColor=Light;status.Padding=new Padding(12,4,12,4);
            tool.adb=Approved(Path.Combine(folder,"platform-tools"));
            UpdateAdb();Tell("就绪。配置仅传入目标手表。完成后，可关闭手表无线调试并退出助手。");
            FormClosing+=(s,e)=>{if(running)e.Cancel=true;};
        }
    }
}
