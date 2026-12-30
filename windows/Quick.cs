using System;
using System.IO;
using System.Net;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;

namespace DirectLink {
// Same single-use DL10/control request as the phone. Wi-Fi credentials stay in memory.
internal sealed class Quick {
    internal const byte Probe=0,Start=7;
    internal readonly string Target,Ssid,Pass;
    internal readonly byte[] Request;
    readonly byte[] replyKey;
    readonly byte mode;
    internal string Name;
    internal IPAddress Address;
    internal Guid Adapter;
    internal Quick(byte[] key,string id,byte[] hello,string selected,byte operation){
        if(hello.Length!=32)throw new IOException("Incomplete Bluetooth response");
        Target=Wire.Hex(hello.Take(16).ToArray());
        if(Target==id||(selected!=null&&Target!=selected))throw new IOException("Phone identity changed. Search again.");
        var nonce=Wire.Random(16);
        var root=Wire.Mac(key,Wire.Utf("DL10/control"),hello,nonce);
        Ssid="DIRECT-DL-"+Wire.Hex(Wire.Mac(root,Wire.Utf("group"))).Substring(0,12);
        Pass=Wire.Hex(Wire.Mac(root,Wire.Utf("wifi"))).Substring(0,32);
        replyKey=Wire.Mac(root,Wire.Utf("reply"));mode=operation;
        var plain=Wire.Join(new[]{mode},Wire.Raw(id),new byte[8],Wire.Utf("PC"));
        using(var a=new Gcm(Wire.Mac(root,Wire.Utf("request"))))
            Request=Wire.Join(nonce,a.Apply(plain,plain.Length,true));
    }
    internal void Open(byte[] value){
        if(value.Length<42||value.Length>113)throw new IOException("Incomplete Bluetooth reply");
        byte[] body;
        using(var a=new Gcm(replyKey))body=a.Apply(value,value.Length,false);
        if(Wire.Hex(body.Skip(1).Take(16).ToArray())!=Target)throw new IOException("Unexpected phone");
        if(body[0]!=mode){
            switch(body[0]){
                case 3:throw new IOException("Phone busy. Stop any previous offline group.");
                case 5:throw new IOException("Turn on Wi-Fi on the phone.");
                case 6:throw new IOException("Manual start is enabled on the phone.");
                default:throw new IOException("Phone could not host Wi-Fi. Try automatic band.");
            }
        }
        Name=Regex.Replace(Encoding.UTF8.GetString(body,25,body.Length-25),@"[\p{Cc}\p{Cf}]","").Trim();
        if(Name.Length==0)throw new IOException("Missing phone name");
        if(mode==Start){
            Address=new IPAddress(body.Skip(17).Take(4).ToArray());
            if(body[17]==0||body[17]>=224||IPAddress.IsLoopback(Address)||body[21]*256+body[22]!=45977)
                throw new IOException("Unexpected phone route");
        }
    }
}
}
