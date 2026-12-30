using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Diagnostics;
using System.Security.Cryptography;
using System.Threading;
using System.Threading.Tasks;
using System.Globalization;
using System.Text.RegularExpressions;

namespace DirectLink {
internal sealed class Peer {
    internal string Id,Name;
    internal IPAddress Address;
    internal DateTime Seen=DateTime.UtcNow;
    internal readonly object Gate=new object();
    internal TcpClient Client;
    internal Wire Session;
    internal bool Taken,Direct;
    public override string ToString(){return Name+"    ·    "+Id.Substring(0,6);}
}
internal sealed class Host : IDisposable {
    readonly string id,name,folder;
    readonly byte[] key;
    readonly bool testing;
    readonly ConcurrentDictionary<string,Peer> peers=new ConcurrentDictionary<string,Peer>();
    readonly ConcurrentDictionary<TcpClient,bool> open=new ConcurrentDictionary<TcpClient,bool>();
    readonly SemaphoreSlim slots=new SemaphoreSlim(24);
    readonly object gate=new object();
    TcpClient active;
    bool busy;
    volatile bool stopped;
    UdpClient udp;
    TcpListener listener;
    internal volatile string Status="Looking for your devices…";
    internal volatile int Percent=-1;
    internal Action<string> History=delegate{};
    internal bool Busy{get{lock(gate)return busy;}}
    internal Peer[] Devices{get{return peers.Values.OrderBy(p=>p.Name).ThenBy(p=>p.Id).ToArray();}}
    internal Host(string id,string name,byte[] key,string folder,bool testing=false){
        this.id=id;this.name=name;this.key=key;this.folder=folder;this.testing=testing;
    }
    internal void Start(){
        Directory.CreateDirectory(folder);
        listener=new TcpListener(IPAddress.Any,Wire.Port);listener.Start(16);
        udp=new UdpClient(Wire.Port);udp.EnableBroadcast=true;
        udp.Client.ReceiveTimeout=1000;
        Task.Run((Action)Accept);Task.Run((Action)Discover);
        Status="Ready to receive";
    }
    static IEnumerable<UnicastIPAddressInformation> Interfaces(){
        return NetworkInterface.GetAllNetworkInterfaces()
            .Where(n=>n.OperationalStatus==OperationalStatus.Up&&
                (n.NetworkInterfaceType==NetworkInterfaceType.Wireless80211||n.NetworkInterfaceType==NetworkInterfaceType.Ethernet))
            .SelectMany(n=>n.GetIPProperties().UnicastAddresses)
            .Where(u=>u.Address.AddressFamily==AddressFamily.InterNetwork&&u.IPv4Mask!=null);
    }
    bool Local(IPAddress remote){
        if(IPAddress.IsLoopback(remote))return testing;
        if(testing)return false;
        var b=remote.GetAddressBytes();
        return Interfaces().Any(x=>{
            var ip=x.Address.GetAddressBytes();var mask=x.IPv4Mask.GetAddressBytes();
            return !remote.Equals(x.Address)&&mask[0]!=0&&Enumerable.Range(0,4).All(i=>((ip[i]^b[i])&mask[i])==0);
        });
    }
    int connecting;
    internal volatile string OfflineHint="";
    internal bool Linking=>Volatile.Read(ref connecting)!=0;
    // Only user-initiated. Bind to the Wi-Fi NIC and use its own on-link DHCP server
    // or gateway, even if another adapter has Internet or a lower route metric.
    internal static bool OnLink(IPAddress local,IPAddress mask,IPAddress dest){
        if(dest==null||mask==null||local==null||local.AddressFamily!=AddressFamily.InterNetwork||
            dest.AddressFamily!=AddressFamily.InterNetwork||mask.AddressFamily!=AddressFamily.InterNetwork||
            local.Equals(dest)||IPAddress.IsLoopback(dest)||dest.Equals(IPAddress.Any)||dest.GetAddressBytes()[0]>=224)return false;
        var a=local.GetAddressBytes();var b=dest.GetAddressBytes();var m=mask.GetAddressBytes();
        return m[0]!=0&&Enumerable.Range(0,4).All(i=>((a[i]^b[i])&m[i])==0);
    }
    static IEnumerable<Tuple<IPAddress,IPAddress>> Routes(Quick target=null){
        foreach(var nic in NetworkInterface.GetAllNetworkInterfaces()){
            if(nic.OperationalStatus!=OperationalStatus.Up||nic.NetworkInterfaceType!=NetworkInterfaceType.Wireless80211)continue;
            if(target!=null&&(!Guid.TryParse(nic.Id,out Guid guid)||guid!=target.Adapter))continue;
            var info=nic.GetIPProperties();
            var hosts=new HashSet<IPAddress>();
            if(target!=null)hosts.Add(target.Address);
            else{
                foreach(var gateway in info.GatewayAddresses)hosts.Add(gateway.Address);
                try{foreach(var address in info.DhcpServerAddresses)hosts.Add(address);}catch(NetworkInformationException){}
            }
            foreach(var u in info.UnicastAddresses){
                if(u.Address.AddressFamily!=AddressFamily.InterNetwork)continue;
                foreach(var host in hosts)
                    if(OnLink(u.Address,u.IPv4Mask,host))yield return Tuple.Create(u.Address,host);
            }
        }
    }
    volatile bool unlink;
    internal void EndDirect(){
        if(Busy)return;
        unlink=true;
        foreach(var p in Devices.Where(p=>p.Direct))p.Client.Close();
    }
    internal void ConnectOffline(Quick target=null){
        if(stopped||testing||Busy||Interlocked.CompareExchange(ref connecting,1,0)!=0)return;
        unlink=false;
        OfflineHint=target==null?"Looking for the phone on your Wi-Fi…":"Verifying the selected phone…";
        Task.Run(()=>{
            try{
                var timer=Stopwatch.StartNew();
                Tuple<IPAddress,IPAddress> pinned=null;
                while(!stopped&&!unlink&&timer.Elapsed.TotalSeconds<35){
                    var candidates=Routes(target).ToList();
                    if(candidates.Count==0)OfflineHint=target==null?"Join the phone’s DIRECT-DL Wi-Fi first":"Waiting for the phone to assign an address…";
                    foreach(var pair in candidates){
                        if(stopped)return;
                        if(pinned!=null&&!pinned.Equals(pair))continue;
                        bool authenticated=false;
                        try{
                            OfflineSession(pair.Item1,pair.Item2,()=>{
                                authenticated=true;pinned=pair;OfflineHint="";
                            },target?.Target);
                        }catch(InvalidDataException){
                            OfflineHint="Check the DirectLink password on both devices";return;
                        }catch{if(stopped)return;}
                        if(authenticated){
                            timer.Restart();
                            // Reconnect only while the original interface and host are still present.
                            if(!Routes(target).Contains(pair))return;
                            pinned=pair;
                            break;
                        }
                        OfflineHint=target==null?"No reply yet · Join DIRECT-DL and keep it connected":"Waiting for the authenticated phone…";
                    }
                    if(pinned!=null&&!candidates.Contains(pinned))break;
                    Thread.Sleep(pinned==null?2000:700);
                }
                OfflineHint=target==null?"Join DIRECT-DL on Wi-Fi and click Manual link":"Disconnected · Use Find phones to reconnect";
            }catch{OfflineHint="Check the Wi-Fi adapter and try again";}
            finally{
                WifiJoin.Leave(target);
                if(unlink)OfflineHint="Disconnected";
                Interlocked.Exchange(ref connecting,0);
            }
        });
    }
    internal void OfflineSession(IPAddress local,IPAddress phone,Action linked,string expected=null){
        if(stopped||!Local(phone))throw new IOException();
        using(var c=new TcpClient(new IPEndPoint(local,0))){
            open[c]=true;
            try{
                if(!c.ConnectAsync(phone,45977).Wait(3000)||!local.Equals(((IPEndPoint)c.Client.LocalEndPoint).Address))throw new IOException();
                c.ReceiveTimeout=c.SendTimeout=5000;
                var stream=c.GetStream();
                using(var read=new BinaryReader(stream,System.Text.Encoding.UTF8,true)){
                    if(!Wire.Same(read.ReadBytes(6),Wire.Utf("DLGO1!")))throw new IOException();
                    var challenge=read.ReadBytes(16);
                    if(challenge.Length!=16)throw new IOException();
                    var msg=Wire.Join(Wire.Utf("DLPC1!"),challenge,Wire.Raw(id));
                    var proof=Wire.Join(msg,Wire.Mac(key,msg));stream.Write(proof,0,proof.Length);
                    if(stream.ReadByte()!=1)throw new InvalidDataException();
                }
                Serve(c,linked,expected);
            }finally{bool dummy;open.TryRemove(c,out dummy);}
        }
    }
    void Discover(){
        byte[] request=Wire.Utf("DLPC1?"),response=Wire.Utf("DLPC1!");
        var next=DateTime.MinValue;
        byte[] nonce=null;
        while(!stopped){
            try{
                if(!testing&&DateTime.UtcNow>=next){
                    next=DateTime.UtcNow.AddSeconds(8);
                    foreach(var p in peers.Values.Where(p=>p.Session==null&&(DateTime.UtcNow-p.Seen).TotalSeconds>30))Forget(p);
                    nonce=Wire.Random(16);
                    var q=Wire.Join(request,nonce,Wire.Mac(key,request,nonce));
                    foreach(var u in Interfaces()){
                        var address=u.Address.GetAddressBytes();var mask=u.IPv4Mask.GetAddressBytes();
                        if(mask[0]==0||mask[3]>=254)continue;
                        for(int i=0;i<4;i++)address[i]=(byte)(address[i]|~mask[i]);
                        try{udp.Send(q,q.Length,new IPEndPoint(new IPAddress(address),Wire.Port));}catch(SocketException){}
                    }
                }
                IPEndPoint ep=new IPEndPoint(IPAddress.Any,0);
                byte[] b=udp.Receive(ref ep);
                if((b.Length!=54&&b.Length!=70)||!Local(ep.Address))continue;
                if(!Wire.Same(Wire.Mac(key,b.Take(b.Length-32).ToArray()),b.Skip(b.Length-32).ToArray()))continue;
                if(b.Length==54&&Wire.Same(request,b.Take(6).ToArray())){
                    var msg=Wire.Join(response,b.Skip(6).Take(16).ToArray(),Wire.Raw(id));
                    var reply=Wire.Join(msg,Wire.Mac(key,msg));udp.Send(reply,reply.Length,ep);
                }else if(b.Length==70&&nonce!=null&&Wire.Same(response,b.Take(6).ToArray())&&Wire.Same(nonce,b.Skip(6).Take(16).ToArray())){
                    string target=Wire.Hex(b.Skip(22).Take(16).ToArray());
                    if(target==id)continue;
                    Peer existing;
                    if(peers.TryGetValue(target,out existing)&&existing.Address.Equals(ep.Address)){
                        existing.Seen=DateTime.UtcNow;continue;
                    }
                    var endpoint=ep.Address;
                    Task.Run(()=>Probe(endpoint,target));
                }
            }catch(SocketException e){if(e.SocketErrorCode!=SocketError.TimedOut)Thread.Sleep(250);}
            catch{if(!stopped)Thread.Sleep(500);}
        }
    }
    static string Clean(string s){return Regex.Replace(s,@"[\p{Cc}\p{Cf}]","").Trim();}
    static string DeviceName(string s){
        string value=Clean(s);if(value.Length==0||value.Length>120)throw new IOException();return value;
    }
    Wire Dial(TcpClient c,Peer p,string mode){
        if(!Local(p.Address))throw new IOException("Network changed");
        if(!c.ConnectAsync(p.Address,Wire.Port).Wait(6000))throw new IOException("PC unavailable");
        var w=new Wire(c,key,p.Id,false);
        try{
            w.Send(mode);w.Send(p.Id);w.Send(id);w.Send(name);
            w.Expect("HERE");w.Expect(p.Id);p.Name=DeviceName(w.Text());return w;
        }catch{w.Dispose();throw;}
    }
    void Probe(IPAddress address,string target){
        var p=new Peer{Address=address,Id=target};
        try{using(var c=new TcpClient())using(var w=Dial(c,p,"INFO")){if(!stopped)peers.TryAdd(target,p);}}catch{}
    }
    void Accept(){
        while(!stopped){
            try{
                TcpClient c=listener.AcceptTcpClient();
                if(!Local(((IPEndPoint)c.Client.RemoteEndPoint).Address)||!slots.Wait(0)){c.Close();continue;}
                open[c]=true;
                Task.Run(()=>{try{Serve(c);}catch{}finally{bool dummy;open.TryRemove(c,out dummy);c.Close();slots.Release();}});
            }catch{if(!stopped)Thread.Sleep(250);}
        }
    }
    void Forget(Peer p){((ICollection<KeyValuePair<string,Peer>>)peers).Remove(new KeyValuePair<string,Peer>(p.Id,p));}
    void Serve(TcpClient c,Action linked=null,string expected=null){
        using(var w=new Wire(c,key,id,true)){
            string mode=w.Text();w.Expect(id);
            if((mode=="DUPLEX")!=(linked!=null))return;
            string who=w.Text();Wire.Raw(who);if(who==id||(expected!=null&&who!=expected))throw new InvalidDataException();
            var p=new Peer{Id=who,Name=DeviceName(w.Text()),Address=((IPEndPoint)c.Client.RemoteEndPoint).Address,Client=c,Session=w};
            w.Send("HERE");w.Send(id);w.Send(name);
            if(mode=="PUSH"){
                if(!Begin(c)){w.Send("BUSY");return;}
                try{w.Timeout(75000);w.Send("READY");Receive(w,p);End("Received from "+p.Name);}
                catch{End("Receive interrupted · Check storage and retry");}
                return;
            }
            if(mode!="LISTEN"&&mode!="DUPLEX")return;
            p.Direct=linked!=null;
            Peer old;
            if(peers.TryGetValue(who,out old)&&old.Client!=null&&!old.Taken)old.Client.Close();
            peers[who]=p;
            try{
                linked?.Invoke();
                w.Timeout(40000);
                while(!stopped){
                    lock(p.Gate){
                        if(!p.Taken)Monitor.Wait(p.Gate,p.Direct?1800:20000);
                        if(p.Taken){while(p.Taken&&!stopped)Monitor.Wait(p.Gate,1000);break;}
                        if(stopped)return;
                        w.Send("PING");
                        string reply=w.Text();
                        if(p.Direct&&reply=="PUSH"){
                            if(!Begin(c)){w.Send("BUSY");return;}
                            try{w.Timeout(75000);w.Send("READY");Receive(w,p);End("Received from "+p.Name);}
                            catch{End("Receive interrupted · Check storage and retry");}
                            return;
                        }
                        if(reply!="PONG")throw new IOException();
                    }
                }
            }finally{Forget(p);}
        }
    }
    bool Begin(TcpClient c){
        lock(gate){if(busy||stopped)return false;busy=true;active=c;Percent=-1;Status="Connecting…";return true;}
    }
    void End(string summary){lock(gate){busy=false;active=null;Percent=-1;Status=summary;}}
    internal void Cancel(){lock(gate){if(active!=null)active.Close();}}
    internal bool Send(Peer p,string[] files){
        if(files.Length==0||!Begin(p.Client))return false;
        Task.Run(()=>{
            bool held=false;
            try{
                Peer now;
                if(!peers.TryGetValue(p.Id,out now)||now!=p)throw new IOException();
                if(p.Session!=null){
                    lock(p.Gate){
                        p.Taken=true;held=true;Monitor.PulseAll(p.Gate);
                        p.Session.Timeout(75000);
                        p.Session.Send("OFFER");p.Session.Send(p.Id);
                        p.Session.Expect("READY");Transmit(p.Session,p,files);
                    }
                }else{
                    using(var c=new TcpClient()){
                        lock(gate)active=c;
                        using(var w=Dial(c,p,"PUSH")){w.Timeout(75000);w.Expect("READY");Transmit(w,p,files);}
                    }
                }
                End("Delivered to "+p.Name+" · "+files.Length+" confirmed");
            }catch{End("Send interrupted · Check the receiver and retry unconfirmed files");}
            finally{if(held){Forget(p);p.Client.Close();lock(p.Gate){p.Taken=false;Monitor.PulseAll(p.Gate);}}}
        });
        return true;
    }
    void Progress(string label,long n,long size,Stopwatch clock){
        Percent=size>0?(int)(100*n/size):-1;
        double speed=n/(1e6*Math.Max(.01,clock.Elapsed.TotalSeconds));
        Status=label+"   ·   "+(Percent<0?"":Percent+"%   ·   ")+speed.ToString("0.0")+" MB/s";
    }
    void Transmit(Wire w,Peer p,string[] files){
        int index=0;
        foreach(string path in files){
            string file=Path.GetFileName(path);
            using(var src=new FileStream(path,FileMode.Open,FileAccess.Read,FileShare.Read,Wire.Chunk,FileOptions.SequentialScan))
            using(var hash=SHA256.Create()){
                if(src.Length>Wire.MaxSize)throw new IOException();
                w.Send("FILE");w.Send(file);w.Send(src.Length.ToString(CultureInfo.InvariantCulture));w.Expect("ACCEPT");
                byte[] b=new byte[Wire.Chunk];int r;long total=0;
                var clock=Stopwatch.StartNew();string label="Sending "+(++index)+"/"+files.Length+" to "+p.Name;
                while((r=src.Read(b,0,b.Length))>0){
                    hash.TransformBlock(b,0,r,null,0);w.Send(b,r);total+=r;Progress(label,total,src.Length,clock);
                }
                hash.TransformFinalBlock(b,0,0);
                w.Send(b,0);w.Send(hash.Hash,32);w.Expect("SAVED");
                if(!Wire.Same(w.Next(),hash.Hash))throw new IOException();
                History("Sent to "+p.Name+"   ·   "+file);
            }
        }
        w.Send("DONE");w.Expect("DONE");
    }
    static string Safe(string input){
        string file=Clean(input);
        foreach(char c in Path.GetInvalidFileNameChars())file=file.Replace(c,'_');
        if(file.Length>155)file=file.Substring(0,155);
        file=file.Trim(' ','.');if(file=="")file="received.bin";
        if(Regex.IsMatch(file,@"^(CON|AUX|PRN|NUL|COM[0-9]|LPT[0-9]) *(\.|$)",RegexOptions.IgnoreCase))file="_"+file;
        return file;
    }
    static string Commit(string temp,string folder,string name){
        for(int i=0;i<1000;i++){
            string path=Path.Combine(folder,i==0?name:Path.GetFileNameWithoutExtension(name)+" ("+i+")"+Path.GetExtension(name));
            try{File.Move(temp,path);return Path.GetFileName(path);}catch(IOException){if(!File.Exists(path))throw;}
        }
        throw new IOException();
    }
    void Receive(Wire w,Peer p){
        while(true){
            string command=w.Text();
            if(command=="DONE"){w.Send("DONE");return;}
            if(command!="FILE")throw new IOException();
            string file=Safe(w.Text());
            long size=long.Parse(w.Text(),CultureInfo.InvariantCulture);
            if(size < -1||size>Wire.MaxSize)throw new IOException();
            string temp=Path.Combine(folder,".dl-"+Guid.NewGuid().ToString("N")+".partial");
            try{
                using(var hash=SHA256.Create()){
                    long n=0;
                    using(var dst=new FileStream(temp,FileMode.CreateNew,FileAccess.Write,FileShare.None,Wire.Chunk,FileOptions.SequentialScan)){
                        w.Send("ACCEPT");var clock=Stopwatch.StartNew();
                        while(true){
                            byte[] block=w.Next();if(block.Length==0)break;n+=block.Length;
                            if(n>Wire.MaxSize||(size>=0&&n>size))throw new IOException();
                            hash.TransformBlock(block,0,block.Length,null,0);dst.Write(block,0,block.Length);
                            Progress("Receiving from "+p.Name,n,size,clock);
                        }
                        hash.TransformFinalBlock(Array.Empty<byte>(),0,0);
                        if((size>=0&&n!=size)||!Wire.Same(hash.Hash,w.Next()))throw new IOException();
                        dst.Flush(true);
                    }
                    // Keep Windows security prompts when a transfer contains executable content.
                    MarkDownloaded(temp);
                    file=Commit(temp,folder,file);History("Received from "+p.Name+"   ·   "+file);
                    w.Send("SAVED");w.Send(hash.Hash,32);
                }
            }finally{try{File.Delete(temp);}catch{}}
        }
    }
    [System.Runtime.InteropServices.DllImport("kernel32.dll",CharSet=System.Runtime.InteropServices.CharSet.Unicode,SetLastError=true)]
    static extern Microsoft.Win32.SafeHandles.SafeFileHandle CreateFile(string path,uint access,uint share,IntPtr sec,uint creation,uint flags,IntPtr template);
    static void MarkDownloaded(string file){
        using(var h=CreateFile(file+":Zone.Identifier",0x40000000,0,IntPtr.Zero,2,0,IntPtr.Zero)){
            if(h.IsInvalid)return;
            using(var s=new FileStream(h,FileAccess.Write)){
                byte[] b=Wire.Utf("[ZoneTransfer]\r\nZoneId=3\r\n");s.Write(b,0,b.Length);
            }
        }
    }
    public void Dispose(){
        stopped=true;Cancel();if(listener!=null)listener.Stop();if(udp!=null)udp.Close();
        foreach(TcpClient c in open.Keys)c.Close();
        foreach(Peer p in peers.Values)if(p.Client!=null)p.Client.Close();
    }
}
}
