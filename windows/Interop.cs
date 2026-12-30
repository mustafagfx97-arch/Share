using System;
using System.IO;
using System.Net;
using System.Threading.Tasks;
using System.Linq;
using System.Threading;
namespace DirectLink {
internal static class Interop {
    static void Offline(Host h,string root){
        var local=IPAddress.Parse("192.168.49.22");
        var mask=IPAddress.Parse("255.255.255.0");
        if(!Host.OnLink(local,mask,IPAddress.Parse("192.168.49.1"))||
            Host.OnLink(local,mask,local)||Host.OnLink(local,mask,IPAddress.Parse("192.168.48.1")))throw new IOException();
        for(int i=0;i<200&&!File.Exists("phone.ready");i++)Thread.Sleep(100);
        if(!File.Exists("phone.ready"))throw new TimeoutException();
        var loop=IPAddress.Loopback;
        h.OfflineSession(loop,loop,()=>Console.WriteLine("Offline linked"));
        string file=Path.Combine(root,"offline.bin");
        if(!File.Exists(file)||!h.Status.StartsWith("Received"))throw new IOException("Missing offline upload");
        using(var ready=new ManualResetEventSlim()){
            var again=Task.Run(()=>h.OfflineSession(loop,loop,()=>ready.Set()));
            if(!ready.Wait(12000))throw new TimeoutException();
            Peer phone=h.Devices.Single(x=>x.Direct);
            if(!h.Send(phone,new[]{file})||!again.Wait(20000)||!h.Status.StartsWith("Delivered"))throw new IOException("Offline return failed");
            Console.WriteLine("PASS offline reconnect and selected return");
        }
    }
    static void QuickTest(){
        const string target="dddddddddddddddddddddddddddddddd";
        for(int i=0;i<150&&!File.Exists("quick.hello");i++)Thread.Sleep(100);
        byte[] hello=File.ReadAllBytes("quick.hello"),key=Wire.Derive("Test-Password-2026");
        const string id="11111111111111111111111111111111";
        try{new Quick(key,id,hello,"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",Quick.Start);throw new Exception("Target changed");}
        catch(IOException){}
        var invitation=new Quick(key,id,hello,target,Quick.Start);
        File.WriteAllBytes("request.tmp",invitation.Request);File.Move("request.tmp","quick.req");
        for(int i=0;i<150&&!File.Exists("quick.reply");i++)Thread.Sleep(100);
        var answer=File.ReadAllBytes("quick.reply");
        invitation.Open(answer);
        if(invitation.Name!="CI Phone"||invitation.Address.ToString()!="192.168.49.1")throw new IOException();
        var doc=new System.Xml.XmlDocument();doc.LoadXml(WifiJoin.Profile(invitation));
        if(doc.GetElementsByTagName("name")[1].InnerText!=invitation.Ssid||
           doc.GetElementsByTagName("keyMaterial")[0].InnerText!=invitation.Pass)throw new IOException();
        var digest=Wire.Mac(key,Wire.Utf(invitation.Ssid),Wire.Utf(invitation.Pass));
        if(!Wire.Same(digest,File.ReadAllBytes("quick.digest")))throw new IOException("Profile differs");
        answer[5]^=1;
        bool rejected=false;
        try{invitation.Open(answer);}catch{rejected=true;}
        if(!rejected)throw new IOException("Modified reply accepted");
        Console.WriteLine("PASS Windows and Android handoff, target, Wi-Fi profile, tamper rejection");
    }
    static void Main(){
        string root=Path.GetFullPath("testdata");
        Directory.CreateDirectory(root);
        using(var h=new Host("11111111111111111111111111111111","Windows test",Wire.Derive("Test-Password-2026"),root,true)){
            h.History=Console.WriteLine;h.Start();
            File.WriteAllText("host.ready","ok");
            QuickTest();
            for(int i=0;i<1200;i++){
                Thread.Sleep(100);
                var chosen=h.Devices.FirstOrDefault(x=>x.Id.StartsWith("bbbb"));
                if(File.Exists(Path.Combine(root,"sample-100.bin"))&&h.Devices.Length==3&&chosen!=null&&!h.Busy){
                    if(!h.Send(chosen,new[]{Path.Combine(root,"sample-1.bin"),Path.Combine(root,"sample-100.bin")}))throw new IOException();
                    for(int j=0;j<1200&&h.Busy;j++)Thread.Sleep(100);
                    Console.WriteLine(h.Status);
                    if(!h.Status.StartsWith("Delivered"))throw new IOException();
                    Offline(h,root);
                    return;
                }
            }
            throw new TimeoutException();
        }
    }
}
}
