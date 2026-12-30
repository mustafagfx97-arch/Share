using System;
using System.IO;
using System.Diagnostics;
using System.Linq;
using System.Threading;
using System.Collections.Concurrent;
using System.Collections.Generic;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.Advertisement;
using Windows.Devices.Bluetooth.GenericAttributeProfile;
using Windows.Storage.Streams;
using Windows.Foundation;

namespace DirectLink {
internal sealed class Phone {
    internal string Name,Id;
    internal ulong Address;
    internal BluetoothAddressType Kind;
    public override string ToString(){return Name+"    ·    "+Id.Substring(0,6);}
}
internal static class Phones {
    static readonly Guid service=new Guid("4e9fb663-3c1a-483a-8800-cd2e626d1001");
    static readonly Guid pipe=new Guid("4e9fb663-3c1a-483a-8800-cd2e626d1002");
    // Called exclusively on worker threads. Bound every WinRT radio operation.
    static T Complete<T>(IAsyncOperation<T> operation,CancellationToken stop,int ms=7000){
        var clock=Stopwatch.StartNew();
        try{
            while(operation.Status==AsyncStatus.Started){
                if(stop.WaitHandle.WaitOne(40)||clock.ElapsedMilliseconds>=ms){
                    operation.Cancel();stop.ThrowIfCancellationRequested();throw new TimeoutException();
                }
            }
            return operation.GetResults();
        }finally{if(operation.Status!=AsyncStatus.Started)operation.Close();}
    }
    internal static void CheckProjection(){
        using(var writer=new DataWriter()){
            writer.WriteBytes(new byte[]{5,42});
            using(var reader=DataReader.FromBuffer(writer.DetachBuffer())){
                if(reader.ReadByte()!=5||reader.ReadByte()!=42)throw new IOException("WinRT buffer failure");
            }
        }
    }
    static byte[] Read(GattCharacteristic c,CancellationToken stop,int ms){
        var result=Complete(c.ReadValueAsync(BluetoothCacheMode.Uncached),stop,ms);
        if(result.Status!=GattCommunicationStatus.Success||result.Value==null||result.Value.Length>160)throw new IOException("Phone did not reply. Check Bluetooth.");
        using(var input=DataReader.FromBuffer(result.Value)){
            byte[] buf=new byte[input.UnconsumedBufferLength];input.ReadBytes(buf);return buf;
        }
    }
    internal static Quick Exchange(Phone p,byte[] key,string id,byte mode,CancellationToken stop){
        using(var device=Complete(BluetoothLEDevice.FromBluetoothAddressAsync(p.Address,p.Kind),stop)){
            if(device==null)throw new IOException("Phone unavailable");
            var result=Complete(device.GetGattServicesForUuidAsync(service,BluetoothCacheMode.Uncached),stop);
            if(result.Status!=GattCommunicationStatus.Success||result.Services.Count==0)throw new IOException("Enable the phone receiver.");
            try{
                var chars=Complete(result.Services[0].GetCharacteristicsForUuidAsync(pipe,BluetoothCacheMode.Uncached),stop);
                if(chars.Status!=GattCommunicationStatus.Success||chars.Characteristics.Count==0)throw new IOException("Check the phone receiver.");
                var c=chars.Characteristics[0];
                var q=new Quick(key,id,Read(c,stop,5500),p.Id,mode);
                using(var writer=new DataWriter()){
                    writer.WriteBytes(q.Request);
                    var status=Complete(c.WriteValueAsync(writer.DetachBuffer(),GattWriteOption.WriteWithResponse),stop);
                    if(status!=GattCommunicationStatus.Success)throw new IOException("Check pairing and update the phone to RC5.");
                }
                q.Open(Read(c,stop,mode==Quick.Start?24000:6000));return q;
            }finally{foreach(var item in result.Services)item.Dispose();}
        }
    }
    internal static void Scan(byte[] key,string id,Action<Phone> found,CancellationToken stop){
        var seen=new ConcurrentDictionary<ulong,bool>();
        var queue=new ConcurrentQueue<Phone>();
        var watcher=new BluetoothLEAdvertisementWatcher();
        watcher.ScanningMode=BluetoothLEScanningMode.Active;
        watcher.AdvertisementFilter.Advertisement.ServiceUuids.Add(service);
        watcher.Received+=(w,e)=>{
            if(seen.Count<10&&seen.TryAdd(e.BluetoothAddress,true))
                queue.Enqueue(new Phone{Address=e.BluetoothAddress,Kind=e.BluetoothAddressType});
        };
        var clock=Stopwatch.StartNew();
        try{
            watcher.Start();
            while(clock.Elapsed.TotalSeconds<16&&!stop.IsCancellationRequested){
                if(watcher.Status==BluetoothLEAdvertisementWatcherStatus.Aborted)throw new IOException("Check Bluetooth on Windows.");
                Phone phone;
                if(!queue.TryDequeue(out phone)){stop.WaitHandle.WaitOne(100);continue;}
                try{
                    var q=Exchange(phone,key,id,Quick.Probe,stop);
                    phone.Id=q.Target;phone.Name=q.Name;found(phone);
                }catch(OperationCanceledException){throw;}
                catch{ /* Ignore unpaired phones and stale advertisements. */ }
            }
        }finally{watcher.Stop();}
    }
}
}
