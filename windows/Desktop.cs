using System;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Windows.Forms;
using System.Threading;
using System.Threading.Tasks;
using Microsoft.Win32;

namespace DirectLink {
internal static class Program {
    [DllImport("user32.dll")] static extern bool SetProcessDPIAware();
    [DllImport("user32.dll", CharSet=CharSet.Unicode)] static extern uint RegisterWindowMessage(string text);
    [DllImport("user32.dll")] static extern bool PostMessage(IntPtr h,uint m,IntPtr w,IntPtr l);
    internal static readonly uint ShowWindowMessage=RegisterWindowMessage("DirectLink-RC3-Show-18eeed3a");
    [STAThread] static int Main(string[] args){
        bool first;
        using(var mutex=new Mutex(true,@"Local\DirectLink-Desktop-872671b2",out first)){
            if(!first){PostMessage(new IntPtr(0xffff),ShowWindowMessage,IntPtr.Zero,IntPtr.Zero);return 0;}
            SetProcessDPIAware();Application.EnableVisualStyles();Application.SetCompatibleTextRenderingDefault(false);
            try{
                if(Environment.GetEnvironmentVariable("GITHUB_ACTIONS")=="true")
                    Application.SetUnhandledExceptionMode(UnhandledExceptionMode.ThrowException);
                var app=new Desktop(args.Contains("--tray"));
                {
                    if(args.Contains("--smoke")&&Environment.GetEnvironmentVariable("GITHUB_ACTIONS")=="true"){
                        Exception issue=null;
                        app.Shown+=(sender,e)=>app.BeginInvoke(new Action(()=>{
                            try{app.CheckUI();}
                            catch(Exception err){issue=err;}
                            finally{Application.ExitThread();}
                        }));
                        Application.Run(app);
                        if(issue!=null)throw new Exception("UI interaction failed",issue);
                        return 0;
                    }
                    Application.Run(app);
                }
                return 0;
            }catch(Exception e){
                if(Environment.GetEnvironmentVariable("GITHUB_ACTIONS")=="true"){File.WriteAllText("ui-error.txt",e.ToString());return 1;}
                MessageBox.Show("DirectLink could not start. Check your Windows account and Downloads folder.","DirectLink");
                return 1;
            }
        }
    }
}
internal sealed class Desktop:Form {
    static readonly Color Bg=Color.FromArgb(12,18,28), Card=Color.FromArgb(23,33,49), Accent=Color.FromArgb(107,232,203),
        Ink=Color.FromArgb(240,246,252), Muted=Color.FromArgb(165,184,206), Sub=Color.FromArgb(34,48,68);
    const string ConfigPath=@"Software\DirectLink\PC1",RunPath=@"Software\Microsoft\Windows\CurrentVersion\Run";
    readonly string folder=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),"Downloads","DirectLink");
    readonly string logDir=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"DirectLink");
    readonly NotifyIcon tray=new NotifyIcon();
    readonly System.Windows.Forms.Timer tick=new System.Windows.Forms.Timer{Interval=350};
    readonly Panel home,setup;
    readonly Label status,summary,link,deviceID,settingsHint,badge;
    readonly Button nearby,offline,send,pick,cancel,save,clear,options;
    readonly ListBox recent;
    readonly ComboBox targets;
    readonly TextBox machine,password;
    readonly CheckBox autorun;
    readonly Panel progress;
    string[] files=Array.Empty<string>();
    string id,peerHash="";
    byte[] key;
    Host host;
    bool exiting,working,hiddenStart;
    string logPath{get{return Path.Combine(logDir,"history.txt");}}
    static Font Face(float size,bool bold=false){return new Font("Segoe UI",size,bold?FontStyle.Bold:FontStyle.Regular,GraphicsUnit.Point);}
    static T Put<T>(Control parent,T view,int x,int y,int w,int h) where T:Control{
        view.SetBounds(x,y,w,h);parent.Controls.Add(view);return view;
    }
    static Label TextAt(Control parent,string value,int x,int y,int w,int h,float size,Color color,bool bold=false){
        return Put(parent,new Label{Text=value,Font=Face(size,bold),ForeColor=color,AutoEllipsis=true,
            TextAlign=ContentAlignment.MiddleLeft,UseMnemonic=false},x,y,w,h);
    }
    static Button ActionAt(Control parent,string title,int x,int y,int w,int h,Action action,bool primary=false){
        var b=Put(parent,new Button{Text=title,FlatStyle=FlatStyle.Flat,Font=Face(10,true),Cursor=Cursors.Hand,
            BackColor=primary?Accent:Sub,ForeColor=primary?Bg:Ink,UseVisualStyleBackColor=false},x,y,w,h);
        b.FlatAppearance.BorderSize=0;b.Click+=(s,e)=>action();return b;
    }
    static TextBox Input(Control parent,int y,bool secret){
        return Put(parent,new TextBox{Font=Face(13),UseSystemPasswordChar=secret,
            MaxLength=secret?128:32,BackColor=Sub,ForeColor=Ink,BorderStyle=BorderStyle.FixedSingle},26,y,540,34);
    }
    static Icon MakeIcon(){
        using(var bitmap=new Bitmap(32,32)){
            using(var g=Graphics.FromImage(bitmap)){
                g.SmoothingMode=SmoothingMode.AntiAlias;g.Clear(Bg);
                using(var p=new Pen(Accent,3)){
                    g.DrawLines(p,new[]{new Point(4,10),new Point(26,10),new Point(20,4)});
                    g.DrawLines(p,new[]{new Point(28,22),new Point(6,22),new Point(12,28)});
                }
            }
            IntPtr handle=bitmap.GetHicon();
            try{using(var icon=Icon.FromHandle(handle))return (Icon)icon.Clone();}finally{DestroyIcon(handle);}
        }
    }
    [DllImport("user32.dll")] static extern bool DestroyIcon(IntPtr handle);
    internal Desktop(bool hidden){
        SuspendLayout();
        Text="DirectLink  •  Windows";StartPosition=FormStartPosition.CenterScreen;ClientSize=new Size(650,708);
        Font=Face(10);BackColor=Bg;ForeColor=Ink;FormBorderStyle=FormBorderStyle.FixedSingle;
        MaximizeBox=false;AutoScaleDimensions=new SizeF(96,96);AutoScaleMode=AutoScaleMode.Dpi;
        AutoScroll=true;Icon=MakeIcon();AllowDrop=true;
        TextAt(this,"DirectLink",28,15,225,48,22,Ink,true);
        badge=TextAt(this,"WINDOWS    /    1.0 RC3",31,61,350,24,9,Accent,true);
        options=ActionAt(this,"Settings",503,30,118,38,()=>Page(!setup.Visible));
        home=Put(this,new Panel{BackColor=Bg},28,100,594,588);
        var top=Put(home,new Panel{BackColor=Card},0,0,594,105);
        link=TextAt(top,"Checking your network",20,10,554,29,10,Accent,true);
        status=TextAt(top,"Ready to receive",20,40,554,38,13,Ink,true);
        var bar=Put(top,new Panel{BackColor=Sub},20,87,554,5);
        progress=Put(bar,new Panel{BackColor=Accent},0,0,0,5);
        TextAt(home,"Send to",0,121,215,33,14,Ink,true);
        nearby=ActionAt(home,"Find phones",409,114,185,39,FindPhones,true);
        offline=ActionAt(home,"Manual link",233,114,168,39,()=>host?.ConnectOffline());
        targets=Put(home,new ComboBox{DropDownStyle=ComboBoxStyle.DropDownList,Font=Face(12),FlatStyle=FlatStyle.Flat,
            BackColor=Sub,ForeColor=Ink},0,162,594,36);
        var drop=Put(home,new Panel{BackColor=Card},0,209,594,99);
        summary=TextAt(drop,"Drop files here or select files",18,10,378,42,11,Ink,true);
        TextAt(drop,"Multiple files supported",18,53,254,26,9,Muted);
        pick=ActionAt(drop,"Choose files",411,26,163,44,Pick);
        clear=ActionAt(drop,"Clear",300,55,77,29,()=>Queue(Array.Empty<string>()));
        send=ActionAt(home,"Send files",0,322,594,48,Send,true);
        cancel=ActionAt(home,"Cancel transfer",0,322,594,48,()=>host?.Cancel());
        TextAt(home,"Recent transfers",0,384,304,38,13,Ink,true);
        ActionAt(home,"Open received folder",385,386,209,35,OpenFolder);
        recent=Put(home,new ListBox{BackColor=Card,ForeColor=Muted,Font=Face(10),BorderStyle=BorderStyle.None,
            IntegralHeight=false,HorizontalScrollbar=true},0,435,594,101);
        TextAt(home,"Use Find phones for Android RC5. Keep Bluetooth and Wi-Fi on. Connecting temporarily switches this PC to the selected phone’s Wi-Fi.",0,542,594,43,9,Muted);
        setup=Put(this,new Panel{BackColor=Card},28,100,594,588);
        TextAt(setup,"Connect this computer",24,18,548,46,18,Ink,true);
        TextAt(setup,"On your phones, install DirectLink RC5. Use the same pairing password on every device.",26,67,540,54,10,Muted);
        TextAt(setup,"Computer name",26,134,540,26,10,Ink,true);
        machine=Input(setup,166,false);
        deviceID=TextAt(setup,"",26,199,540,25,9,Muted);
        TextAt(setup,"Pairing password",26,236,540,25,10,Ink,true);
        password=Input(setup,268,true);
        settingsHint=TextAt(setup,"8–128 characters. Use a strong, unique passphrase.",26,303,540,47,9,Muted);
        autorun=Put(setup,new CheckBox{Text="Start in the background when I sign in to Windows",ForeColor=Ink,
            FlatStyle=FlatStyle.Flat},26,357,540,35);
        save=ActionAt(setup,"Save and connect",26,408,540,48,()=>Save(),true);
        TextAt(setup,"Allow DirectLink on trusted private networks in Windows Firewall. Anyone using your pairing password can send files. Received files are never opened automatically.",26,472,540,91,10,Muted);
        Directory.CreateDirectory(logDir);Directory.CreateDirectory(folder);
        try{if(File.Exists(logPath))recent.Items.AddRange(File.ReadAllLines(logPath).Take(60).ToArray());}catch{}
        using(var cfg=Registry.CurrentUser.CreateSubKey(ConfigPath)){
            id=(string)cfg.GetValue("Id",Wire.Hex(Wire.Random(16)));Wire.Raw(id);cfg.SetValue("Id",id);
            machine.Text=(string)cfg.GetValue("Name",Environment.MachineName);
            try{var saved=cfg.GetValue("Pair") as byte[];if(saved!=null)key=ProtectedData.Unprotect(saved,null,DataProtectionScope.CurrentUser);}catch{key=null;}
        }
        using(var run=Registry.CurrentUser.OpenSubKey(RunPath))autorun.Checked=run?.GetValue("DirectLink")!=null;
        deviceID.Text="Device ID   ·   "+id.Substring(0,6);
        var menu=new ContextMenuStrip();
        menu.Items.Add("Show DirectLink",null,(s,e)=>Restore());
        menu.Items.Add("Received files",null,(s,e)=>OpenFolder());
        menu.Items.Add("Exit",null,(s,e)=>{if(CanQuit()){exiting=true;Close();}});
        tray.Icon=Icon;tray.Text="DirectLink";tray.ContextMenuStrip=menu;tray.DoubleClick+=(s,e)=>Restore();tray.Visible=true;
        DragEnter+=(s,e)=>{if(home.Visible&&e.Data.GetDataPresent(DataFormats.FileDrop))e.Effect=DragDropEffects.Copy;};
        DragDrop+=(s,e)=>{if(home.Visible&&!Busy())Queue((string[])e.Data.GetData(DataFormats.FileDrop));};
        tick.Tick+=(s,e)=>RefreshView();tick.Start();
        hiddenStart=hidden&&key!=null;
        if(key!=null)Connect();else Page(true);
        Shown+=(s,e)=>{if(hiddenStart&&host!=null)Hide();};
        ResumeLayout(true);
    }
    protected override void WndProc(ref Message m){if(m.Msg==Program.ShowWindowMessage){Restore();return;}base.WndProc(ref m);}
    void Restore(){Show();WindowState=FormWindowState.Normal;Activate();}
    bool Busy(){return host!=null&&host.Busy;}
    void Page(bool config){
        if(Busy()||working)return;
        setup.Visible=config;home.Visible=!config;
        if(config)setup.BringToFront();else home.BringToFront();
        options.Text=config?"Back":"Settings";options.Enabled=!config||host!=null;
        AcceptButton=config?save:null;
        if(config&&key!=null)settingsHint.Text="Leave blank to keep the saved password.";
        password.Clear();
    }
    async void Save(){
        if(Busy()||working)return;
        string n=machine.Text.Trim(),pw=password.Text;
        if(n.Length==0){settingsHint.Text="Enter a name for this computer.";return;}
        if((key==null||pw.Length>0)&&(pw.Length<8||String.IsNullOrWhiteSpace(pw))){
            settingsHint.Text="Enter at least eight characters.";return;
        }
        working=true;save.Enabled=false;options.Enabled=false;save.Text="Connecting…";
        try{
            byte[] derived=pw.Length==0?key:await Task.Run(()=>Wire.Derive(pw));
            if(Busy()){settingsHint.Text="Wait for the transfer to finish.";return;}
            using(var cfg=Registry.CurrentUser.CreateSubKey(ConfigPath)){
                cfg.SetValue("Pair",ProtectedData.Protect(derived,null,DataProtectionScope.CurrentUser),RegistryValueKind.Binary);
                cfg.SetValue("Name",n);
            }
            using(var run=Registry.CurrentUser.CreateSubKey(RunPath)){
                if(autorun.Checked)run.SetValue("DirectLink","\""+Application.ExecutablePath+"\" --tray");
                else run.DeleteValue("DirectLink",false);
            }
            key=derived;password.Clear();working=false;Connect();
        }catch{settingsHint.Text="Windows could not save settings. Check this account's permissions.";}
        finally{working=false;save.Enabled=true;save.Text="Save and connect";options.Enabled=host!=null||home.Visible;}
    }
    void Connect(){
        host?.Dispose();peerHash="init";targets.Items.Clear();
        host=new Host(id,machine.Text.Trim(),key,folder);
        host.History=entry=>{if(IsHandleCreated&&!IsDisposed)BeginInvoke(new Action(()=>AddHistory(entry)));};
        try{host.Start();Page(false);RefreshView();}
        catch{host.Dispose();host=null;Page(true);settingsHint.Text="Cannot listen on port 45976. Close other copies and try again.";}
    }
    void AddHistory(string entry){
        recent.Items.Insert(0,DateTime.Now.ToString("HH:mm")+"     "+entry);
        if(recent.Items.Count>60)recent.Items.RemoveAt(recent.Items.Count-1);
        try{File.WriteAllLines(logPath,recent.Items.Cast<string>());}catch{}
        if(entry.StartsWith("Received"))tray.ShowBalloonTip(3000,"DirectLink","File saved in Downloads → DirectLink",ToolTipIcon.Info);
    }
    void Queue(string[] incoming){
        if(incoming==null||incoming.Any(p=>!File.Exists(p))){MessageBox.Show("Select regular files only.");return;}
        files=incoming;
        summary.Text=files.Length==0?"Drop files here or select files":Path.GetFileName(files[0])+(files.Length>1?"   + "+(files.Length-1)+" more":"");
        RefreshView();
    }
    void Pick(){using(var dialog=new OpenFileDialog{Multiselect=true,Title="Choose files to send"}){
        if(dialog.ShowDialog(this)==DialogResult.OK)Queue(dialog.FileNames);
    }}
    void FindPhones(){
        if(host==null||Busy()||working)return;
        if(host.Linking){host.EndDirect();return;}
        working=true;
        try{
            using(var picker=new SearchWindow(id,key)){
                if(picker.ShowDialog(this)==DialogResult.OK&&picker.Connected!=null){
                    if(Busy()){WifiJoin.Leave(picker.Connected);return;}
                    preferred=picker.Connected.Target;host.ConnectOffline(picker.Connected);
                }
            }
        }finally{working=false;RefreshView();}
    }
    string preferred;
    void Send(){
        var peer=targets.SelectedItem as Peer;
        if(peer==null||host==null||files.Length==0)return;
        if(host.Send(peer,files))Queue(Array.Empty<string>());
    }
    void RefreshView(){
        if(host==null)return;
        var list=host.Devices;bool busy=Busy();
        string signature=String.Join(";",list.Select(p=>p.Id+p.Name+":"+p.GetHashCode()));
        if(!targets.DroppedDown&&signature!=peerHash){
            var prior=targets.SelectedItem as Peer;
            targets.Items.Clear();targets.Items.AddRange(list);
            if(preferred!=null&&list.Any(p=>p.Direct&&p.Id==preferred)){
                targets.SelectedItem=list.First(p=>p.Direct&&p.Id==preferred);
                preferred=null;
            }else if(prior!=null)targets.SelectedItem=list.FirstOrDefault(p=>p.Id==prior.Id);
            if(list.Length==0){targets.Items.Add("Searching for paired devices…");targets.SelectedIndex=0;}
            else if(targets.SelectedIndex<0){targets.Items.Insert(0,"Choose a device");targets.SelectedIndex=0;}
            peerHash=signature;
        }
        badge.Text="WINDOWS   /   "+machine.Text+"   ·   "+id.Substring(0,6);
        bool direct=list.Any(p=>p.Direct);
        link.Text=(direct?"WI-FI DIRECT":"LOCAL NETWORK")+"    •    "+list.Length+" ONLINE";
        nearby.Enabled=!busy&&!working;
        nearby.Text=host.Linking?(direct?"Disconnect":"Stop connecting"):"Find phones";
        offline.Enabled=!busy&&!working&&!host.Linking;
        offline.Visible=!host.Linking;
        status.Text=!busy&&list.Length==0&&host.OfflineHint.Length>0?host.OfflineHint:
            !busy&&list.Length==0&&host.Status=="Ready to receive"?"No device yet · Click Find phones":host.Status;
        progress.Width=progress.Parent.ClientSize.Width*Math.Max(0,Math.Min(100,host.Percent))/100;
        targets.Enabled=!busy&&list.Length>0;
        send.Enabled=!busy&&files.Length>0&&targets.SelectedItem is Peer;
        send.Visible=!busy;cancel.Visible=busy;clear.Visible=files.Length>0&&!busy;
        pick.Enabled=!busy;options.Enabled=!busy&&!working;
        if(!working)save.Enabled=!busy;
    }
    void OpenFolder(){try{Directory.CreateDirectory(folder);Process.Start(new ProcessStartInfo(folder){UseShellExecute=true});}catch{MessageBox.Show(folder);}}
    bool CanQuit(){return !Busy()||MessageBox.Show("Stop the current transfer and exit?","DirectLink",MessageBoxButtons.YesNo)==DialogResult.Yes;}
    protected override void OnFormClosing(FormClosingEventArgs e){
        if(!exiting&&e.CloseReason==CloseReason.UserClosing){e.Cancel=true;Hide();return;}
        base.OnFormClosing(e);
    }
    protected override void Dispose(bool disposing){
        if(disposing&&!IsDisposed){tick.Dispose();host?.Dispose();tray.Visible=false;tray.Dispose();}
        base.Dispose(disposing);
    }
    sealed class SearchWindow : Form {
        readonly ListBox phones;
        readonly Button join,rescan;
        readonly Label state;
        readonly CancellationTokenSource lifetime=new CancellationTokenSource();
        readonly string id;
        readonly byte[] key;
        CancellationTokenSource scan;
        Task search;
        internal Quick Connected;
        bool joining;
        internal SearchWindow(string id,byte[] key){
            this.id=id;this.key=key;
            Text="DirectLink  •  Nearby phones";StartPosition=FormStartPosition.CenterParent;
            BackColor=Bg;ForeColor=Ink;Font=Face(10);FormBorderStyle=FormBorderStyle.FixedDialog;
            MaximizeBox=MinimizeBox=false;AutoScaleDimensions=new SizeF(96,96);AutoScaleMode=AutoScaleMode.Dpi;
            ClientSize=new Size(518,377);
            TextAt(this,"Nearby phones",24,12,458,40,18,Ink,true);
            TextAt(this,"Enable the RC5 receiver and Bluetooth. Connecting switches this PC to the phone’s temporary Wi-Fi, without a router.",24,56,472,56,10,Muted);
            phones=Put(this,new ListBox{BackColor=Card,ForeColor=Ink,BorderStyle=BorderStyle.None,
                Font=Face(12),IntegralHeight=false},24,124,470,104);
            state=TextAt(this,"",24,232,470,68,10,Accent,true);
            rescan=ActionAt(this,"Search again",24,310,175,42,Scan);
            join=ActionAt(this,"Connect",216,310,278,42,Join,true);
            phones.SelectedIndexChanged+=(s,e)=>join.Enabled=!joining&&phones.SelectedItem is Phone;
            Shown+=(s,e)=>Scan();
            FormClosing+=(s,e)=>lifetime.Cancel();
        }
        async void Scan(){
            if(joining||lifetime.IsCancellationRequested)return;
            phones.Items.Clear();join.Enabled=rescan.Enabled=false;
            state.Text="Looking for phones with the same pairing password…";
            var current=CancellationTokenSource.CreateLinkedTokenSource(lifetime.Token);
            scan=current;
            try{
                search=Task.Run(()=>Phones.Scan(key,id,p=>{
                    if(current.IsCancellationRequested)return;
                    BeginInvoke(new Action(()=>{
                        if(current.IsCancellationRequested||IsDisposed||phones.Items.Cast<Phone>().Any(x=>x.Id==p.Id))return;
                        phones.Items.Add(p);state.Text="Select the phone and click Connect.";
                    }));
                },current.Token));
                await search;
                if(!current.IsCancellationRequested&&phones.Items.Count==0)
                    state.Text="No paired phones found. Check Bluetooth, the receiver and password, or try the manual connection.";
            }catch{if(!current.IsCancellationRequested)state.Text="Bluetooth unavailable. Enable it or use Manual link.";}
            finally{if(!current.IsCancellationRequested)rescan.Enabled=true;}
        }
        async void Join(){
            var phone=phones.SelectedItem as Phone;
            if(phone==null||joining)return;
            joining=true;phones.Enabled=rescan.Enabled=join.Enabled=false;
            scan.Cancel();
            state.Text="Requesting a private network from "+phone.Name+"…";
            var token=lifetime.Token;
            Quick selected=null;
            try{
                try{await search;}catch{}
                token.ThrowIfCancellationRequested();
                selected=await Task.Run(()=>Phones.Exchange(phone,key,id,Quick.Start,token));
                token.ThrowIfCancellationRequested();
                state.Text="Joining the selected phone’s Wi-Fi…";
                await Task.Run(()=>WifiJoin.Join(selected,token));
                token.ThrowIfCancellationRequested();
                Connected=selected;DialogResult=DialogResult.OK;
            }catch(Exception error){
                WifiJoin.Leave(selected);
                if(token.IsCancellationRequested)return;
                state.Text=error is IOException?error.Message:"Could not connect. Check Bluetooth and the phone receiver.";
                joining=false;phones.Enabled=rescan.Enabled=join.Enabled=true;
            }
        }
    }
    internal void CheckUI(){
        Application.DoEvents();
        if(!setup.Visible||!password.Visible||!save.Visible)throw new Exception("Pairing page not visible");
        using(var image=new Bitmap(Width,Height)){DrawToBitmap(image,ClientRectangle);image.Save("setup.png");}
        machine.Text="CI Windows";password.Text="Test-Password-2026";save.PerformClick();
        var clock=Stopwatch.StartNew();
        while(working&&clock.Elapsed.TotalSeconds<40){Application.DoEvents();Thread.Sleep(25);}
        if(!home.Visible||host==null||!offline.Visible||!nearby.Visible||!pick.Visible||!targets.Visible)throw new Exception("Dashboard unavailable: "+settingsHint.Text);
        using(var picker=new SearchWindow(id,key)){
            picker.Show(this);Application.DoEvents();
            if(!picker.Visible)throw new Exception("Phone picker unavailable");
            using(var screen=new Bitmap(picker.Width,picker.Height)){
                picker.DrawToBitmap(screen,picker.ClientRectangle);screen.Save("phones.png");
            }
            picker.Close();Application.DoEvents();
        }
        // Exercise the actual WinRT buffer projection even on a runner without a BLE adapter.
        Phones.CheckProjection();
        Queue(new[]{Application.ExecutablePath});Application.DoEvents();
        using(var image=new Bitmap(Width,Height)){DrawToBitmap(image,ClientRectangle);image.Save("dashboard.png");}
        Close();Application.DoEvents();if(Visible||!tray.Visible)throw new Exception("Tray failed");Restore();if(!Visible)throw new Exception("Restore failed");
        using(var cfg=Registry.CurrentUser.OpenSubKey(ConfigPath)){
            if(!Wire.Same(key,ProtectedData.Unprotect((byte[])cfg.GetValue("Pair"),null,DataProtectionScope.CurrentUser)))throw new Exception("Settings mismatch");
        }
        Registry.CurrentUser.DeleteSubKeyTree(ConfigPath);
    }
}
}
