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
        throw new ArgumentException("Only loopback tests are supported");
    }
}
