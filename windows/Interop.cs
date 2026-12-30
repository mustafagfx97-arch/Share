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
    static void Main(){
        string root=Path.GetFullPath("testdata");
        Directory.CreateDirectory(root);
        using(var h=new Host("11111111111111111111111111111111","Windows test",Wire.Derive("Test-Password-2026"),root,true)){
            h.History=Console.WriteLine;h.Start();
            File.WriteAllText("host.ready","ok");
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
