using System;
using System.IO;
using System.Linq;
using System.Threading;
namespace DirectLink {
internal static class Interop {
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
                    return;
                }
            }
            throw new TimeoutException();
        }
    }
}
}
