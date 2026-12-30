using System;
using System.IO;
using System.Linq;
using System.Net.Sockets;
using System.Net;
using System.Security.Cryptography;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;

namespace DirectLink {
// Use the OS crypto provider on Windows 10/11, without a separate .NET runtime download.
internal sealed unsafe class Gcm : IDisposable {
    [StructLayout(LayoutKind.Sequential)]
    struct Auth {
        internal int size,version;
        internal byte* nonce; internal int nonceLen;
        internal byte* aad; internal int aadLen;
        internal byte* tag; internal int tagLen;
        internal byte* context; internal int contextLen;
        internal int accumulatedAad; internal ulong accumulatedData;
        internal int flags;
    }
    [DllImport("bcrypt.dll",CharSet=CharSet.Unicode)]
    static extern int BCryptOpenAlgorithmProvider(out IntPtr handle,string alg,string impl,int flags);
    [DllImport("bcrypt.dll",CharSet=CharSet.Unicode)]
    static extern int BCryptSetProperty(IntPtr obj,string property,byte[] val,int size,int flags);
    [DllImport("bcrypt.dll")]
    static extern int BCryptGenerateSymmetricKey(IntPtr alg,out IntPtr key,IntPtr obj,int size,byte[] raw,int len,int flags);
    [DllImport("bcrypt.dll")]
    static extern int BCryptEncrypt(IntPtr key,byte* input,int len,ref Auth info,IntPtr iv,int ivLen,
        byte* output,int capacity,out int written,int flags);
    [DllImport("bcrypt.dll")]
    static extern int BCryptDecrypt(IntPtr key,byte* input,int len,ref Auth info,IntPtr iv,int ivLen,
        byte* output,int capacity,out int written,int flags);
    [DllImport("bcrypt.dll")] static extern int BCryptDestroyKey(IntPtr key);
    static IntPtr provider;
    IntPtr key;
    ulong counter;
    static void Check(int code){if(code!=0)throw new CryptographicException("Authentication failed");}
    static Gcm(){
        Check(BCryptOpenAlgorithmProvider(out provider,"AES",null,0));
        byte[] mode=Encoding.Unicode.GetBytes("ChainingModeGCM\0");
        Check(BCryptSetProperty(provider,"ChainingMode",mode,mode.Length,0));
    }
    internal Gcm(byte[] raw){Check(BCryptGenerateSymmetricKey(provider,out key,IntPtr.Zero,0,raw,raw.Length,0));}
    internal byte[] Apply(byte[] input,int count,bool send){
        byte[] nonce=new byte[12];
        ulong seq=counter++;
        for(int i=11;i>=4;i--){nonce[i]=(byte)seq;seq>>=8;}
        int n=send?count:count-16;
        byte[] output=new byte[Math.Max(1,send?n+16:n)];
        fixed(byte* src=input,dst=output,iv=nonce){
            Auth auth=new Auth{size=sizeof(Auth),version=1,nonce=iv,nonceLen=12,tag=(send?dst:src)+n,tagLen=16};
            int written;
            if(send)Check(BCryptEncrypt(key,src,n,ref auth,IntPtr.Zero,0,dst,n,out written,0));
            else Check(BCryptDecrypt(key,src,n,ref auth,IntPtr.Zero,0,dst,n,out written,0));
            if(written!=n)throw new IOException("Frame size mismatch");
        }
        return !send&&n==0?Array.Empty<byte>():output;
    }
    public void Dispose(){if(key!=IntPtr.Zero){BCryptDestroyKey(key);key=IntPtr.Zero;}}
}
internal sealed class Wire : IDisposable {
    internal const int Chunk=262144,Port=45976;
    internal const long MaxSize=25L*1024*1024*1024;
    internal static byte[] Utf(string value){return Encoding.UTF8.GetBytes(value);}
    internal static byte[] Join(params byte[][] fields){return fields.SelectMany(x=>x).ToArray();}
    internal static byte[] Random(int n){byte[] b=new byte[n];using(var r=RandomNumberGenerator.Create())r.GetBytes(b);return b;}
    internal static string Hex(byte[] b){return BitConverter.ToString(b).Replace("-","").ToLowerInvariant();}
    internal static byte[] Raw(string s){
        if(!System.Text.RegularExpressions.Regex.IsMatch(s,@"\A[a-f0-9]{32}\z"))throw new IOException("Invalid ID");
        byte[] b=new byte[16];for(int i=0;i<b.Length;i++)b[i]=Convert.ToByte(s.Substring(2*i,2),16);return b;
    }
    internal static byte[] Mac(byte[] key,params byte[][] chunks){using(var h=new HMACSHA256(key))return h.ComputeHash(Join(chunks));}
    internal static byte[] Derive(string password){
        if(password.Length<8||password.Length>128||String.IsNullOrWhiteSpace(password))throw new ArgumentException("Use 8–128 characters.");
        using(var p=new Rfc2898DeriveBytes(Utf(password),Utf("DirectLink-v6-pairing-password"),600000,HashAlgorithmName.SHA256))
            return p.GetBytes(16);
    }
    internal static bool Same(byte[] a,byte[] b){
        if(a.Length!=b.Length)return false;int diff=0;
        for(int i=0;i<a.Length;i++)diff|=a[i]^b[i];return diff==0;
    }
    readonly NetworkStream stream;
    Gcm tx,rx;
    static readonly byte[] magic={0x44,0x4c,0x10,0x01};
    internal Wire(TcpClient client,byte[] group,string receiver,bool server){
        client.NoDelay=true;client.SendTimeout=client.ReceiveTimeout=8000;
        client.SendBufferSize=client.ReceiveBufferSize=1048576;
        client.Client.SetSocketOption(SocketOptionLevel.Socket,SocketOptionName.KeepAlive,true);
        stream=client.GetStream();
        byte[] a,b;
        if(server){a=Random(32);Write(Join(magic,a));b=Read(32);}
        else{if(!Same(Read(4),magic))throw new IOException("Wrong protocol");a=Read(32);b=Random(32);Write(b);}
        byte[] k=Mac(group,Utf("DLPC1/session"),Raw(receiver));
        byte[] c=Mac(k,Utf("DL10/client"),a,b),d=Mac(k,Utf("DL10/server"),a,b);
        try{
            tx=new Gcm(server?d:c);rx=new Gcm(server?c:d);
            if(server){Expect("hello");Send("ready");}else{Send("hello");Expect("ready");}
        }catch{Dispose();throw;}
    }
    internal void Timeout(int ms){stream.ReadTimeout=stream.WriteTimeout=ms;}
    byte[] Read(int n){
        var b=new byte[n];
        for(int offset=0;offset<n;){int r=stream.Read(b,offset,n-offset);if(r==0)throw new EndOfStreamException();offset+=r;}
        return b;
    }
    void Write(byte[] b){stream.Write(b,0,b.Length);}
    internal void Send(byte[] b,int n){
        if(n>Chunk||n<0)throw new IOException();
        var cipher=tx.Apply(b,n,true);
        Write(BitConverter.GetBytes(IPAddress.HostToNetworkOrder(cipher.Length)));Write(cipher);
    }
    internal void Send(string s){byte[] b=Utf(s);Send(b,b.Length);}
    internal byte[] Next(){
        int n=IPAddress.NetworkToHostOrder(BitConverter.ToInt32(Read(4),0));
        if(n<16||n>Chunk+16)throw new IOException("Invalid frame");
        return rx.Apply(Read(n),n,false);
    }
    internal string Text(){byte[] b=Next();if(b.Length>4096)throw new IOException("Metadata too long");return Encoding.UTF8.GetString(b);}
    internal void Expect(string s){if(Text()!=s)throw new IOException("Missing confirmation");}
    public void Dispose(){if(tx!=null)tx.Dispose();if(rx!=null)rx.Dispose();stream.Dispose();}
}
}
