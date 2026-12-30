using System;
using System.IO;
using System.Diagnostics;
using System.Net.NetworkInformation;
using System.Text;
using System.Threading;
using System.Runtime.InteropServices;

namespace DirectLink {
// Temporary Native Wi-Fi profile. No netsh, saved credentials, command line or XML file.
internal static class WifiJoin {
    [StructLayout(LayoutKind.Sequential,CharSet=CharSet.Unicode)]
    struct ConnectParams {
        internal uint Mode;
        [MarshalAs(UnmanagedType.LPWStr)] internal string Xml;
        internal IntPtr Ssid,Bssids;
        internal uint Bss,Flags;
    }
    [DllImport("wlanapi.dll")] static extern uint WlanOpenHandle(uint v,IntPtr r,out uint actual,out IntPtr client);
    [DllImport("wlanapi.dll")] static extern uint WlanCloseHandle(IntPtr client,IntPtr r);
    [DllImport("wlanapi.dll")] static extern uint WlanEnumInterfaces(IntPtr client,IntPtr r,out IntPtr list);
    [DllImport("wlanapi.dll")] static extern void WlanFreeMemory(IntPtr ptr);
    [DllImport("wlanapi.dll")] static extern uint WlanConnect(IntPtr client,ref Guid nic,ref ConnectParams p,IntPtr r);
    [DllImport("wlanapi.dll")] static extern uint WlanQueryInterface(IntPtr client,ref Guid nic,uint op,IntPtr r,out uint size,out IntPtr data,IntPtr type);
    [DllImport("wlanapi.dll")] static extern uint WlanDisconnect(IntPtr client,ref Guid nic,IntPtr r);
    delegate void Notice(IntPtr notification,IntPtr context);
    [DllImport("wlanapi.dll")] static extern uint WlanRegisterNotification(IntPtr client,uint source,bool ignore,Notice call,IntPtr context,IntPtr r,out uint old);
    static void Check(uint code){
        if(code==5)throw new IOException("Allow Windows location access for desktop Wi-Fi.");
        if(code!=0)throw new IOException("Windows Wi-Fi error "+code+". Check the adapter.");
    }
    internal static string Profile(Quick q){
        return "<WLANProfile xmlns=\"http://www.microsoft.com/networking/WLAN/profile/v1\"><name>"+q.Ssid+
            "</name><SSIDConfig><SSID><name>"+q.Ssid+"</name></SSID></SSIDConfig><connectionType>ESS</connectionType>"+
            "<connectionMode>manual</connectionMode><MSM><security><authEncryption><authentication>WPA2PSK</authentication>"+
            "<encryption>AES</encryption><useOneX>false</useOneX></authEncryption><sharedKey><keyType>passPhrase</keyType>"+
            "<protected>false</protected><keyMaterial>"+q.Pass+"</keyMaterial></sharedKey></security></MSM></WLANProfile>";
    }
    static bool Matches(IntPtr client,Quick q){
        // WLAN_CONNECTION_ATTRIBUTES starts with state, mode, WCHAR[256], DOT11_SSID.
        uint result=WlanQueryInterface(client,ref q.Adapter,7,IntPtr.Zero,out uint count,out IntPtr data,IntPtr.Zero);
        if(result==5023)return false; // disconnected
        Check(result);
        try{
            if(count<556||Marshal.ReadInt32(data)!=1||Marshal.ReadInt32(data,520)!=q.Ssid.Length)return false;
            var bytes=new byte[q.Ssid.Length];Marshal.Copy(IntPtr.Add(data,524),bytes,0,bytes.Length);
            return Encoding.ASCII.GetString(bytes)==q.Ssid;
        }finally{WlanFreeMemory(data);}
    }
    internal static void Leave(Quick q){
        if(q==null||q.Adapter==Guid.Empty)return;
        try{
            if(WlanOpenHandle(2,IntPtr.Zero,out _,out IntPtr h)!=0)return;
            try{if(Matches(h,q))WlanDisconnect(h,ref q.Adapter,IntPtr.Zero);}
            finally{WlanCloseHandle(h,IntPtr.Zero);}
        }catch{}
    }
    internal static void Join(Quick q,CancellationToken stop){
        stop.ThrowIfCancellationRequested();
        Check(WlanOpenHandle(2,IntPtr.Zero,out _,out IntPtr h));
        var changed=new AutoResetEvent(false);
        Notice signal=(p,c)=>{try{changed.Set();}catch(ObjectDisposedException){}};
        try{
            Check(WlanEnumInterfaces(h,IntPtr.Zero,out IntPtr list));
            try{
                if(Marshal.ReadInt32(list)==0)throw new IOException("Enable Windows Wi-Fi first.");
                q.Adapter=Marshal.PtrToStructure<Guid>(IntPtr.Add(list,8));
            }finally{WlanFreeMemory(list);}
            if(Matches(h,q))return;
            WlanRegisterNotification(h,8,false,signal,IntPtr.Zero,IntPtr.Zero,out _);
            var request=new ConnectParams{Mode=1,Xml=Profile(q),Bss=1};
            for(int i=0;i<2;i++){
                stop.ThrowIfCancellationRequested();
                Check(WlanConnect(h,ref q.Adapter,ref request,IntPtr.Zero));
                var timer=Stopwatch.StartNew();
                while(timer.Elapsed.TotalSeconds<13){
                    WaitHandle.WaitAny(new[]{changed,stop.WaitHandle},900);
                    stop.ThrowIfCancellationRequested();
                    if(Matches(h,q))return;
                }
            }
            throw new IOException("Wi-Fi join failed. Try automatic band on Android.");
        }finally{
            WlanCloseHandle(h,IntPtr.Zero);GC.KeepAlive(signal);changed.Dispose();
        }
    }
}
}
