using System;
using System.IO;
using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.RegularExpressions;
using System.Security.Cryptography;
using System.Threading.Tasks;
using System.Collections.Generic;

namespace Huanliu {
    internal sealed class WatchTool {
        public const string Id="cn.huanliu.watch";
        public const string ApkName="APK_FILENAME_HERE";
        public const string Sha="APK_DIGEST_HERE";
        public string adb;
        public string endpoint;
        public static string Digest(string path) {
            using(var fs=File.OpenRead(path)) using(var hash=SHA256.Create())
                return BitConverter.ToString(hash.ComputeHash(fs)).Replace("-","").ToLowerInvariant();
        }
        public static string Address(string input){
            string s=input.Trim();
            if(!Regex.IsMatch(s,@"^[0-9]{1,3}(\.[0-9]{1,3}){3}:[0-9]{1,5}$"))throw new Exception("按手表显示输入 IP 地址和端口，例如 192.168.1.6:37111");
            string[] parts=s.Split(':');int port=int.Parse(parts[1]);IPAddress addr;
            if(!IPAddress.TryParse(parts[0],out addr)||addr.ToString()!=parts[0]||port<1||port>65535)throw new Exception("请核对 IP 地址和端口");
            byte[] b=addr.GetAddressBytes();
            if(!(b[0]==10||b[0]==192&&b[1]==168||b[0]==172&&b[1]>=16&&b[1]<32||b[0]==169&&b[1]==254))
                throw new Exception("请使用同一局域网中手表上显示的私有 IPv4 地址");
            return s;
        }
        public string Command(string args,string stdin=null,int timeout=25000) {
            if(string.IsNullOrEmpty(adb)||!File.Exists(adb))throw new Exception("请先选择 Android 平台工具中的 adb.exe");
            var psi=new ProcessStartInfo(adb,args){UseShellExecute=false,CreateNoWindow=true,
                RedirectStandardError=true,RedirectStandardInput=true,RedirectStandardOutput=true,
                StandardOutputEncoding=Encoding.UTF8,StandardErrorEncoding=Encoding.UTF8,WorkingDirectory=Path.GetDirectoryName(adb)};
            using(var p=Process.Start(psi)){
                var stdout=p.StandardOutput.ReadToEndAsync();
                var stderr=p.StandardError.ReadToEndAsync();
                if(stdin!=null)p.StandardInput.WriteLine(stdin);
                p.StandardInput.Close();
                if(!p.WaitForExit(timeout)){try{p.Kill();}catch{}throw new Exception("等待手表超时，请确认无线调试仍打开");}
                string output=(stdout.Result+"\n"+stderr.Result).Trim();
                if(p.ExitCode!=0){
                    Match match=Regex.Match(output,"INSTALL_[A-Z_]+");
                    if(match.Success)throw new Exception("安装失败 "+match.Value);
                    if(output.Contains("SecurityException"))throw new Exception("此系统拒绝了权限操作，可以继续使用本机代理");
                    throw new Exception("手表未响应或拒绝了操作，请核对连接端口与配对状态");
                }
                return output;
            }
        }
        public string Device(string args,int timeout=25000){
            if(string.IsNullOrEmpty(endpoint))throw new Exception("请先连接目标手表");
            return Command("-s "+endpoint+" "+args,null,timeout);
        }
        public string Pair(string target,string pin) {
            if(!Regex.IsMatch(pin,"^[0-9]{6}$"))throw new Exception("请输入无线调试页显示的 6 位配对码");
            if(!Command("pair "+Address(target),pin).Contains("Successfully paired"))throw new Exception("配对失败，请打开「配对新设备」并检查配对端口");
            return "已配对。返回手表无线调试主页面，用主页面显示的连接端口连接。";
        }
        public string Connect(string target){
            string addr=Address(target);
            endpoint=null;
            string r=Command("connect "+addr);
            if(!r.Contains("connected to"))throw new Exception("请核对连接端口，配对端口不能用于这一步");
            endpoint=addr;
            try{
                Verify();
                string model=Device("shell getprop ro.product.model");
                return "已连接 "+model+"  ·  请选择安装或传入配置。";
            }catch{endpoint=null;throw;}
        }
        public void Verify(){
            if(!Device("shell pm list features").Contains("feature:android.hardware.type.watch"))
                throw new Exception("目标设备没有声明手表功能，已停止");
            int sdk;
            if(!int.TryParse(Device("shell getprop ro.build.version.sdk"),out sdk)||sdk<33)
                throw new Exception("需要 Android 13 或以上版本的 Wear OS 手表");
            var abis=Device("shell getprop ro.product.cpu.abilist").Split(',');
            if(Array.IndexOf(abis,"armeabi-v7a")<0 && Array.IndexOf(abis,"arm64-v8a")<0)
                throw new Exception("手表不支持 ARMv7 或 ARM64，已停止安装");
        }
        public string Install(string file){
            Verify();
            if(!File.Exists(file)||Digest(file)!=Sha)throw new Exception("请将同一发行包内的 "+ApkName+" 与本助手放在同一文件夹");
            if(!Device("install -r \""+file+"\"",180000).Contains("Success"))throw new Exception("安装失败，请检查手表空间与安装许可");
            Device("shell am start -n "+Id+"/.Home");
            return "已打开环流。点「导入配置」或「管理配置 → 添加新配置」，再点「电脑传入」。";
        }
        public void CheckInstalled(){
            Verify();
            string line=Device("shell pm path "+Id);
            var result=Regex.Match(line,@"^package:(/data/app/[a-zA-Z0-9_+./=~-]+/base\.apk)\s*$");
            if(!result.Success)throw new Exception("未找到环流，请先安装");
            if(!Device("shell sha256sum "+result.Groups[1].Value,60000).StartsWith(Sha,StringComparison.OrdinalIgnoreCase))
                throw new Exception("已安装的环流与本助手版本不匹配，请先安装同包 APK");
        }
        public string Authorize(bool grant){
            CheckInstalled();
            if(!grant&&Device("shell settings get global http_proxy")=="127.0.0.1:17890")throw new Exception("请先在手表上停止并恢复代理");
            Device("shell pm "+(grant?"grant ":"revoke ")+Id+" android.permission.WRITE_SECURE_SETTINGS");
            return grant?"已授权。手表启动后，打开「系统代理」并点「本次启用」。":"已撤销系统设置权限。";
        }
        public string Recover(){
            Verify();
            if(Device("shell settings get global http_proxy")!="127.0.0.1:17890")return "当前未设置环流的代理地址，未做任何改动。";
            Device("shell settings put global http_proxy :0");
            if(Device("shell settings get global http_proxy")!=":0")throw new Exception("系统未确认清除，请检查手表设置");
            return "已清除 127.0.0.1:17890 的代理设置。请重新打开环流。";
        }
        static byte[] Proof(string code,byte kind,byte[] a,byte[] b,byte[] data){
            using(var h=new HMACSHA256(Encoding.ASCII.GetBytes(code))){
                byte[] prefix=new byte[33];prefix[0]=kind;
                Buffer.BlockCopy(a,0,prefix,1,16);Buffer.BlockCopy(b,0,prefix,17,16);
                h.TransformBlock(prefix,0,prefix.Length,prefix,0);
                h.TransformFinalBlock(data,0,data.Length);
                return h.Hash;
            }
        }
        public static void Transfer(int local,string pin,byte[] data,bool isUrl){
            if(!Regex.IsMatch(pin,"^[0-9]{6}$"))throw new Exception("请输入环流「电脑传入」页上的 6 位接收码");
            if(data.Length==0||data.Length>(isUrl?8192:2097152))throw new Exception("配置为空或过大，上限为 2 MB");
            using(var socket=new TcpClient()){
                socket.ReceiveTimeout=12000;socket.SendTimeout=10000;
                socket.Connect(IPAddress.Loopback,local);
                using(var stream=socket.GetStream()){
                    var first=new byte[16];
                    using(var random=RandomNumberGenerator.Create()){random.GetBytes(first);}
                    stream.Write(Encoding.ASCII.GetBytes("HL11"),0,4);stream.Write(first,0,16);
                    var reader=new BinaryReader(stream);
                    byte[] second=reader.ReadBytes(16),response=reader.ReadBytes(32);
                    if(second.Length!=16||response.Length!=32)throw new Exception("请打开环流的电脑传入页");
                    byte[] expected=Proof(pin,1,first,second,new byte[0]);
                    int diff=0;
                    for(int i=0;i<32;i++)diff|=expected[i]^response[i];
                    if(diff!=0)throw new Exception("接收码不匹配，未发送配置");
                    stream.WriteByte((byte)(isUrl?1:0));
                    byte[] length=BitConverter.GetBytes(IPAddress.HostToNetworkOrder(data.Length));
                    stream.Write(length,0,4);
                    stream.Write(Proof(pin,(byte)(isUrl?3:2),first,second,data),0,32);
                    stream.Write(data,0,data.Length);
                    if(stream.ReadByte()!=2)throw new Exception("未收到手表确认，请重新传输");
                }
            }
        }
        public string Send(string pin,byte[] data,bool isUrl){
            try{
                CheckInstalled();
                int port;
                if(!int.TryParse(Device("forward tcp:0 tcp:18439"),out port))throw new Exception("无法建立临时传输通道");
                try{Transfer(port,pin,data,isUrl);}
                finally{try{Device("forward --remove tcp:"+port);}catch{}}
                return "配置已传入，请在手表上确认检查结果，看到已保存后即可独立使用。";
            }finally{Array.Clear(data,0,data.Length);}
        }
    }
}
