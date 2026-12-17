using System;
using System.IO;
using Huanliu;
class TransferTest {
    static void Main(string[] argv){
        if(argv[0]=="loopback"){
            string code=Console.ReadLine();
            string wrong=code=="000000"?"111111":"000000";
            bool url=argv[1]=="url";
            byte[] sample=System.Text.Encoding.UTF8.GetBytes(url?"https://example.invalid/profile":"proxies: []");
            bool rejected=false;
            try {WatchTool.Transfer(18439,wrong,sample,url);} catch(Exception){rejected=true;}
            if(!rejected)throw new Exception("invalid code accepted");
            WatchTool.Transfer(18439,code,sample,url);return;
        }
        var tool=new WatchTool(){adb=Path.GetFullPath("sdk/platform-tools/adb.exe"),endpoint="emulator-5580"};
        if(argv[0]=="grant")tool.Authorize(true);
        else if(argv[0]=="revoke")tool.Authorize(false);
        else if(argv[0]=="recover")Console.WriteLine(tool.Recover());
        else {tool.Send(argv[0],File.ReadAllBytes(argv[1]),false);Console.WriteLine("Delivered.");}
    }
}
