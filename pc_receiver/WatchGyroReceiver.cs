using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Windows.Forms;
using Microsoft.Win32;

namespace WatchGyroReceiver
{
    internal static class NativeMethods
    {
        public const uint MOUSEEVENTF_MOVE = 0x0001;
        public const uint MOUSEEVENTF_LEFTDOWN = 0x0002;
        public const uint MOUSEEVENTF_LEFTUP = 0x0004;
        public const uint MOUSEEVENTF_RIGHTDOWN = 0x0008;
        public const uint MOUSEEVENTF_RIGHTUP = 0x0010;
        public const uint MOUSEEVENTF_MIDDLEDOWN = 0x0020;
        public const uint MOUSEEVENTF_MIDDLEUP = 0x0040;
        public const uint MOUSEEVENTF_WHEEL = 0x0800;

        public const uint KEYEVENTF_KEYUP = 0x0002;
        public const uint KEYEVENTF_UNICODE = 0x0004;
        public const uint INPUT_KEYBOARD = 1;

        public const byte VK_SHIFT = 0x10;
        public const byte VK_CONTROL = 0x11;
        public const byte VK_MENU = 0x12;
        public const byte VK_LWIN = 0x5B;
        public const byte VK_RETURN = 0x0D;

        [DllImport("user32.dll")]
        public static extern bool SetProcessDPIAware();

        [DllImport("user32.dll")]
        public static extern void mouse_event(uint dwFlags, int dx, int dy, int dwData, UIntPtr dwExtraInfo);

        [DllImport("user32.dll")]
        public static extern void keybd_event(byte bVk, byte bScan, uint dwFlags, UIntPtr dwExtraInfo);

        [DllImport("user32.dll", SetLastError = true)]
        public static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

        [StructLayout(LayoutKind.Sequential)]
        public struct INPUT
        {
            public uint type;
            public INPUTUNION U;
        }

        [StructLayout(LayoutKind.Explicit)]
        public struct INPUTUNION
        {
            [FieldOffset(0)]
            public MOUSEINPUT mi;
            [FieldOffset(0)]
            public KEYBDINPUT ki;
            [FieldOffset(0)]
            public HARDWAREINPUT hi;
        }

        [StructLayout(LayoutKind.Sequential)]
        public struct MOUSEINPUT
        {
            public int dx;
            public int dy;
            public uint mouseData;
            public uint dwFlags;
            public uint time;
            public IntPtr dwExtraInfo;
        }

        [StructLayout(LayoutKind.Sequential)]
        public struct KEYBDINPUT
        {
            public ushort wVk;
            public ushort wScan;
            public uint dwFlags;
            public uint time;
            public IntPtr dwExtraInfo;
        }

        [StructLayout(LayoutKind.Sequential)]
        public struct HARDWAREINPUT
        {
            public uint uMsg;
            public ushort wParamL;
            public ushort wParamH;
        }
    }

    public class ReceiverForm : Form
    {
        private const int UDP_PORT = 25800;
        private const string REG_RUN_PATH = @"Software\Microsoft\Windows\CurrentVersion\Run";
        private const string REG_APP_NAME = "WatchGyroReceiver";
        private const int MAX_LOG_LINES = 50;

        private static readonly Color BgColor = Color.FromArgb(11, 18, 32);
        private static readonly Color CardColor = Color.FromArgb(20, 28, 43);
        private static readonly Color BtnColor = Color.FromArgb(30, 41, 59);
        private static readonly Color CyanColor = Color.FromArgb(56, 189, 248);
        private static readonly Color GreenColor = Color.FromArgb(52, 211, 153);
        private static readonly Color AmberColor = Color.FromArgb(245, 158, 11);
        private static readonly Color RedColor = Color.FromArgb(239, 68, 68);
        private static readonly Color TextPrimary = Color.FromArgb(248, 250, 252);
        private static readonly Color TextSecondary = Color.FromArgb(148, 163, 184);

        private readonly bool startMinimized;
        private readonly NotifyIcon trayIcon;
        private readonly Label statusLabel;
        private readonly Panel statusDot;
        private readonly Label hostInfoLabel;
        private readonly TextBox logBox;
        private readonly CheckBox autoStartCheck;
        private readonly Queue<string> logLines = new Queue<string>();

        private UdpClient udpServer;
        private Thread listenThread;
        private volatile bool running = true;
        private volatile bool allowRealExit = false;

        private long packetCount = 0;
        private string lastClientIp = "";
        private bool suppressAutoStartEvent = false;
        private bool shownTrayTip = false;
        private float dpiScale = 1.0f;

        private int S(int px)
        {
            return (int)Math.Round(px * dpiScale);
        }

        public ReceiverForm(bool startMinimized)
        {
            this.startMinimized = startMinimized;

            using (Graphics g = Graphics.FromHwnd(IntPtr.Zero))
            {
                dpiScale = Math.Max(1.0f, g.DpiX / 96.0f);
            }
            this.AutoScaleMode = AutoScaleMode.None;

            this.Text = "陀螺仪鼠标与遥控器 PC 接收端 v3.1";
            this.ClientSize = new Size(S(500), S(475));
            this.FormBorderStyle = FormBorderStyle.FixedSingle;
            this.MaximizeBox = false;
            this.StartPosition = FormStartPosition.CenterScreen;
            this.BackColor = BgColor;
            this.ForeColor = TextPrimary;
            this.Font = new Font("Microsoft YaHei UI", 9.5f, FontStyle.Regular);

            Icon exeIcon = null;
            try
            {
                exeIcon = Icon.ExtractAssociatedIcon(Application.ExecutablePath);
            }
            catch
            {
                exeIcon = SystemIcons.Application;
            }
            this.Icon = exeIcon;

            // ========== 1. 状态栏卡片 ==========
            Panel statusCard = CreateCard(S(16), S(14), S(468), S(52));
            statusDot = new Panel();
            statusDot.Size = new Size(S(10), S(10));
            statusDot.Location = new Point(S(14), S(21));
            statusDot.BackColor = CyanColor;
            statusCard.Controls.Add(statusDot);

            statusLabel = new Label();
            statusLabel.Text = "监听中 · 等待手表/手机连接 (UDP 25800)";
            statusLabel.ForeColor = TextPrimary;
            statusLabel.Font = new Font("Microsoft YaHei UI", 9.5f, FontStyle.Bold);
            statusLabel.Location = new Point(S(32), S(14));
            statusLabel.Size = new Size(S(424), S(26));
            statusCard.Controls.Add(statusLabel);
            this.Controls.Add(statusCard);

            // ========== 2. 本机网络信息卡片 ==========
            Panel infoCard = CreateCard(S(16), S(76), S(468), S(102));
            Label infoTitle = new Label();
            infoTitle.Text = "本机信息（手表 / 手机同 Wi-Fi 下可自动发现，无需手动输 IP）";
            infoTitle.ForeColor = TextSecondary;
            infoTitle.Font = new Font("Microsoft YaHei UI", 8.5f, FontStyle.Regular);
            infoTitle.Location = new Point(S(12), S(10));
            infoTitle.Size = new Size(S(444), S(22));
            infoCard.Controls.Add(infoTitle);

            hostInfoLabel = new Label();
            hostInfoLabel.Text = BuildHostInfoText();
            hostInfoLabel.ForeColor = CyanColor;
            hostInfoLabel.Font = new Font("Consolas", 9.5f, FontStyle.Bold);
            hostInfoLabel.Location = new Point(S(12), S(34));
            hostInfoLabel.Size = new Size(S(444), S(60));
            infoCard.Controls.Add(hostInfoLabel);
            this.Controls.Add(infoCard);

            // ========== 3. 实时日志卡片 ==========
            Panel logCard = CreateCard(S(16), S(188), S(468), S(162));
            Label logTitle = new Label();
            logTitle.Text = "实时状态日志";
            logTitle.ForeColor = TextSecondary;
            logTitle.Font = new Font("Microsoft YaHei UI", 8.5f, FontStyle.Regular);
            logTitle.Location = new Point(S(12), S(8));
            logTitle.Size = new Size(S(444), S(22));
            logCard.Controls.Add(logTitle);

            logBox = new TextBox();
            logBox.Multiline = true;
            logBox.ReadOnly = true;
            logBox.ScrollBars = ScrollBars.Vertical;
            logBox.BorderStyle = BorderStyle.None;
            logBox.BackColor = Color.FromArgb(15, 22, 35);
            logBox.ForeColor = Color.FromArgb(203, 213, 225);
            logBox.Font = new Font("Consolas", 8.5f, FontStyle.Regular);
            logBox.Location = new Point(S(12), S(32));
            logBox.Size = new Size(S(444), S(120));
            logCard.Controls.Add(logBox);
            this.Controls.Add(logCard);

            // ========== 4. 操作栏 ==========
            Button firewallBtn = CreateButton("一键放行防火墙", S(16), S(364), S(156), S(38), CyanColor, Color.FromArgb(0, 30, 43));
            firewallBtn.Click += OnFirewallClick;
            this.Controls.Add(firewallBtn);

            autoStartCheck = new CheckBox();
            autoStartCheck.Text = "开机自启";
            autoStartCheck.ForeColor = TextPrimary;
            autoStartCheck.Location = new Point(S(182), S(370));
            autoStartCheck.Size = new Size(S(106), S(26));
            suppressAutoStartEvent = true;
            autoStartCheck.Checked = IsAutoStartEnabled();
            suppressAutoStartEvent = false;
            autoStartCheck.CheckedChanged += OnAutoStartChanged;
            this.Controls.Add(autoStartCheck);

            Button hideBtn = CreateButton("隐藏到托盘", S(292), S(364), S(108), S(38), BtnColor, TextPrimary);
            hideBtn.Click += delegate { MinimizeToTray(); };
            this.Controls.Add(hideBtn);

            Button exitBtn = CreateButton("退出", S(408), S(364), S(76), S(38), Color.FromArgb(69, 26, 33), Color.FromArgb(252, 165, 165));
            exitBtn.Click += delegate { ExitApp(); };
            this.Controls.Add(exitBtn);

            Label tipLabel = new Label();
            tipLabel.Text = "提示：关闭窗口 (X) 会隐藏到右下角托盘继续运行；双击托盘图标可恢复界面。";
            tipLabel.ForeColor = TextSecondary;
            tipLabel.Font = new Font("Microsoft YaHei UI", 8.2f, FontStyle.Regular);
            tipLabel.Location = new Point(S(16), S(416));
            tipLabel.Size = new Size(S(468), S(40));
            this.Controls.Add(tipLabel);

            // ========== 5. 系统托盘 ==========
            ContextMenuStrip trayMenu = new ContextMenuStrip();
            ToolStripMenuItem showItem = new ToolStripMenuItem("显示主界面");
            showItem.Click += delegate { RestoreFromTray(); };
            ToolStripMenuItem fwItem = new ToolStripMenuItem("一键放行防火墙");
            fwItem.Click += OnFirewallClick;
            ToolStripMenuItem exitItem = new ToolStripMenuItem("退出程序");
            exitItem.Click += delegate { ExitApp(); };
            trayMenu.Items.Add(showItem);
            trayMenu.Items.Add(fwItem);
            trayMenu.Items.Add(new ToolStripSeparator());
            trayMenu.Items.Add(exitItem);

            trayIcon = new NotifyIcon();
            trayIcon.Icon = exeIcon;
            trayIcon.Text = "陀螺仪鼠标接收端 (UDP 25800)";
            trayIcon.ContextMenuStrip = trayMenu;
            trayIcon.Visible = true;
            trayIcon.DoubleClick += delegate { RestoreFromTray(); };

            this.FormClosing += OnFormClosingHandler;
            AppendLog("接收端已启动，正在监听 UDP " + UDP_PORT + " 端口...");
            StartUdpListener();
        }

        protected override void SetVisibleCore(bool value)
        {
            if (startMinimized && !IsHandleCreated)
            {
                CreateHandle();
                value = false;
            }
            base.SetVisibleCore(value);
        }

        private void OnFormClosingHandler(object sender, FormClosingEventArgs e)
        {
            if (!allowRealExit && e.CloseReason == CloseReason.UserClosing)
            {
                e.Cancel = true;
                MinimizeToTray();
            }
        }

        private void MinimizeToTray()
        {
            this.Hide();
            if (!shownTrayTip)
            {
                shownTrayTip = true;
                trayIcon.ShowBalloonTip(1800, "陀螺仪鼠标接收端", "程序已隐藏到系统托盘，继续后台接收控鼠信号。", ToolTipIcon.Info);
            }
        }

        private void RestoreFromTray()
        {
            this.Show();
            this.WindowState = FormWindowState.Normal;
            this.Activate();
        }

        private void ExitApp()
        {
            allowRealExit = true;
            running = false;
            try
            {
                if (udpServer != null) udpServer.Close();
            }
            catch { }
            try
            {
                trayIcon.Visible = false;
                trayIcon.Dispose();
            }
            catch { }
            Application.Exit();
        }

        private void StartUdpListener()
        {
            listenThread = new Thread(UdpLoop);
            listenThread.IsBackground = true;
            listenThread.Start();
        }

        private void UdpLoop()
        {
            try
            {
                udpServer = new UdpClient();
                udpServer.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
                udpServer.EnableBroadcast = true;
                udpServer.Client.Bind(new IPEndPoint(IPAddress.Any, UDP_PORT));
            }
            catch (SocketException ex)
            {
                SafeUi(delegate
                {
                    statusDot.BackColor = RedColor;
                    statusLabel.Text = "端口 25800 被占用（请先关闭旧版接收窗口）";
                    AppendLog("绑定端口失败: " + ex.Message);
                });
                return;
            }

            IPEndPoint remoteEp = new IPEndPoint(IPAddress.Any, 0);
            while (running)
            {
                try
                {
                    byte[] data = udpServer.Receive(ref remoteEp);
                    if (data == null || data.Length == 0) continue;

                    if (IsDiscoverOrPing(data))
                    {
                        byte[] reply = Encoding.UTF8.GetBytes("HELLO:" + Environment.MachineName);
                        udpServer.Send(reply, reply.Length, remoteEp);
                        string clientIp = remoteEp.Address.ToString();
                        SafeUi(delegate
                        {
                            lastClientIp = clientIp;
                            statusDot.BackColor = GreenColor;
                            statusLabel.Text = "已连接: " + clientIp + " | 已收包: " + packetCount;
                            AppendLog("[握手] 已发现设备 " + clientIp + ":" + remoteEp.Port);
                        });
                        continue;
                    }

                    HandleControlPacket(data, remoteEp.Address.ToString());
                }
                catch (SocketException)
                {
                    if (!running) break;
                }
                catch (ObjectDisposedException)
                {
                    break;
                }
                catch (Exception ex)
                {
                    if (!running) break;
                    SafeUi(delegate { AppendLog("处理异常: " + ex.Message); });
                }
            }
        }

        private static bool IsDiscoverOrPing(byte[] data)
        {
            if (data.Length >= 8)
            {
                string head8 = Encoding.ASCII.GetString(data, 0, 8);
                if (head8 == "DISCOVER") return true;
            }
            if (data.Length >= 4)
            {
                string head4 = Encoding.ASCII.GetString(data, 0, 4);
                if (head4 == "PING") return true;
            }
            return false;
        }

        private void HandleControlPacket(byte[] data, string senderIp)
        {
            byte pktType = data[0];

            if (pktType == 11 && data.Length >= 2)
            {
                string text = Encoding.UTF8.GetString(data, 1, data.Length - 1);
                if (!string.IsNullOrEmpty(text))
                {
                    SendUnicodeText(text);
                    OnPacketHandled(senderIp, "[文本] " + text);
                }
                return;
            }

            if (data.Length < 3) return;

            if (pktType == 1)
            {
                sbyte dx = unchecked((sbyte)data[1]);
                sbyte dy = unchecked((sbyte)data[2]);
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_MOVE, dx, dy, 0, UIntPtr.Zero);
                OnPacketHandled(senderIp, null);
            }
            else if (pktType == 2)
            {
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_LEFTDOWN, 0, 0, 0, UIntPtr.Zero);
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_LEFTUP, 0, 0, 0, UIntPtr.Zero);
                OnPacketHandled(senderIp, "[鼠标] 左键单击 (" + senderIp + ")");
            }
            else if (pktType == 3)
            {
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_RIGHTDOWN, 0, 0, 0, UIntPtr.Zero);
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_RIGHTUP, 0, 0, 0, UIntPtr.Zero);
                OnPacketHandled(senderIp, "[鼠标] 右键单击 (" + senderIp + ")");
            }
            else if (pktType == 4)
            {
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_LEFTDOWN, 0, 0, 0, UIntPtr.Zero);
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_LEFTUP, 0, 0, 0, UIntPtr.Zero);
                Thread.Sleep(50);
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_LEFTDOWN, 0, 0, 0, UIntPtr.Zero);
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_LEFTUP, 0, 0, 0, UIntPtr.Zero);
                OnPacketHandled(senderIp, "[鼠标] 左键双击 (" + senderIp + ")");
            }
            else if (pktType == 5)
            {
                sbyte wheel = unchecked((sbyte)data[2]);
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_WHEEL, 0, 0, wheel * 120, UIntPtr.Zero);
                OnPacketHandled(senderIp, null);
            }
            else if (pktType == 6)
            {
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_LEFTDOWN, 0, 0, 0, UIntPtr.Zero);
                OnPacketHandled(senderIp, null);
            }
            else if (pktType == 7)
            {
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_LEFTUP, 0, 0, 0, UIntPtr.Zero);
                OnPacketHandled(senderIp, null);
            }
            else if (pktType == 8)
            {
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_MIDDLEDOWN, 0, 0, 0, UIntPtr.Zero);
                NativeMethods.mouse_event(NativeMethods.MOUSEEVENTF_MIDDLEUP, 0, 0, 0, UIntPtr.Zero);
                OnPacketHandled(senderIp, "[鼠标] 中键点击");
            }
            else if (pktType == 10)
            {
                byte vk = data[1];
                byte mod = data[2];
                SendVkCombo(vk, mod);
                OnPacketHandled(senderIp, "[按键] VK=0x" + vk.ToString("X2") + (mod != 0 ? " mod=" + mod : ""));
            }
            else if (pktType == 12)
            {
                byte vk = data[1];
                NativeMethods.keybd_event(vk, 0, 0, UIntPtr.Zero);
                OnPacketHandled(senderIp, null);
            }
            else if (pktType == 13)
            {
                byte vk = data[1];
                NativeMethods.keybd_event(vk, 0, NativeMethods.KEYEVENTF_KEYUP, UIntPtr.Zero);
                OnPacketHandled(senderIp, null);
            }
        }

        private void OnPacketHandled(string senderIp, string logMsg)
        {
            long count = Interlocked.Increment(ref packetCount);
            if (logMsg != null || senderIp != lastClientIp || (count % 30 == 0))
            {
                SafeUi(delegate
                {
                    lastClientIp = senderIp;
                    statusDot.BackColor = GreenColor;
                    statusLabel.Text = "已连接: " + senderIp + " | 已收包: " + count;
                    if (logMsg != null) AppendLog(logMsg);
                });
            }
        }

        private static void SendVkCombo(byte vk, byte modMask)
        {
            List<byte> mods = new List<byte>();
            if ((modMask & 1) != 0) mods.Add(NativeMethods.VK_CONTROL);
            if ((modMask & 2) != 0) mods.Add(NativeMethods.VK_MENU);
            if ((modMask & 4) != 0) mods.Add(NativeMethods.VK_SHIFT);
            if ((modMask & 8) != 0) mods.Add(NativeMethods.VK_LWIN);

            for (int i = 0; i < mods.Count; i++)
                NativeMethods.keybd_event(mods[i], 0, 0, UIntPtr.Zero);

            NativeMethods.keybd_event(vk, 0, 0, UIntPtr.Zero);
            NativeMethods.keybd_event(vk, 0, NativeMethods.KEYEVENTF_KEYUP, UIntPtr.Zero);

            for (int i = mods.Count - 1; i >= 0; i--)
                NativeMethods.keybd_event(mods[i], 0, NativeMethods.KEYEVENTF_KEYUP, UIntPtr.Zero);
        }

        private static void SendUnicodeText(string text)
        {
            List<NativeMethods.INPUT> inputs = new List<NativeMethods.INPUT>();
            for (int i = 0; i < text.Length; i++)
            {
                char ch = text[i];
                if (ch == '\n')
                {
                    FlushInputs(inputs);
                    NativeMethods.keybd_event(NativeMethods.VK_RETURN, 0, 0, UIntPtr.Zero);
                    NativeMethods.keybd_event(NativeMethods.VK_RETURN, 0, NativeMethods.KEYEVENTF_KEYUP, UIntPtr.Zero);
                    continue;
                }
                NativeMethods.INPUT down = new NativeMethods.INPUT();
                down.type = NativeMethods.INPUT_KEYBOARD;
                down.U.ki = new NativeMethods.KEYBDINPUT
                {
                    wVk = 0,
                    wScan = ch,
                    dwFlags = NativeMethods.KEYEVENTF_UNICODE,
                    time = 0,
                    dwExtraInfo = IntPtr.Zero
                };
                NativeMethods.INPUT up = new NativeMethods.INPUT();
                up.type = NativeMethods.INPUT_KEYBOARD;
                up.U.ki = new NativeMethods.KEYBDINPUT
                {
                    wVk = 0,
                    wScan = ch,
                    dwFlags = NativeMethods.KEYEVENTF_UNICODE | NativeMethods.KEYEVENTF_KEYUP,
                    time = 0,
                    dwExtraInfo = IntPtr.Zero
                };
                inputs.Add(down);
                inputs.Add(up);
            }
            FlushInputs(inputs);
        }

        private static void FlushInputs(List<NativeMethods.INPUT> inputs)
        {
            if (inputs.Count == 0) return;
            NativeMethods.INPUT[] arr = inputs.ToArray();
            NativeMethods.SendInput((uint)arr.Length, arr, Marshal.SizeOf(typeof(NativeMethods.INPUT)));
            inputs.Clear();
        }

        private void OnFirewallClick(object sender, EventArgs e)
        {
            try
            {
                ProcessStartInfo psi = new ProcessStartInfo();
                psi.FileName = "cmd.exe";
                psi.Arguments = "/c netsh advfirewall firewall delete rule name=\"WatchGyroMouseUDP\" >nul 2>&1 & netsh advfirewall firewall add rule name=\"WatchGyroMouseUDP\" dir=in action=allow protocol=UDP localport=25800 profile=any";
                psi.Verb = "runas";
                psi.WindowStyle = ProcessWindowStyle.Hidden;
                psi.CreateNoWindow = true;
                Process p = Process.Start(psi);
                if (p != null)
                {
                    p.WaitForExit(5000);
                    if (p.ExitCode == 0)
                    {
                        AppendLog("[防火墙] 已成功放行 UDP 25800 端口！");
                    }
                    else
                    {
                        AppendLog("[防火墙] 配置返回码: " + p.ExitCode);
                    }
                }
            }
            catch (Exception ex)
            {
                AppendLog("[防火墙] 未授权或取消: " + ex.Message);
            }
        }

        private void OnAutoStartChanged(object sender, EventArgs e)
        {
            if (suppressAutoStartEvent) return;
            try
            {
                using (RegistryKey key = Registry.CurrentUser.OpenSubKey(REG_RUN_PATH, true))
                {
                    if (key != null)
                    {
                        if (autoStartCheck.Checked)
                        {
                            key.SetValue(REG_APP_NAME, "\"" + Application.ExecutablePath + "\" --minimized");
                            AppendLog("[设置] 已开启开机自动启动（后台托盘运行）");
                        }
                        else
                        {
                            key.DeleteValue(REG_APP_NAME, false);
                            AppendLog("[设置] 已关闭开机自动启动");
                        }
                    }
                }
            }
            catch (Exception ex)
            {
                AppendLog("[设置] 修改开机自启失败: " + ex.Message);
            }
        }

        private static bool IsAutoStartEnabled()
        {
            try
            {
                using (RegistryKey key = Registry.CurrentUser.OpenSubKey(REG_RUN_PATH, false))
                {
                    return key != null && key.GetValue(REG_APP_NAME) != null;
                }
            }
            catch
            {
                return false;
            }
        }

        private static string BuildHostInfoText()
        {
            List<string> ips = new List<string>();
            try
            {
                foreach (NetworkInterface ni in NetworkInterface.GetAllNetworkInterfaces())
                {
                    if (ni.OperationalStatus != OperationalStatus.Up) continue;
                    if (ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
                    IPInterfaceProperties props = ni.GetIPProperties();
                    foreach (UnicastIPAddressInformation ua in props.UnicastAddresses)
                    {
                        if (ua.Address.AddressFamily == AddressFamily.InterNetwork &&
                            !IPAddress.IsLoopback(ua.Address))
                        {
                            string ipStr = ua.Address.ToString();
                            if (!ipStr.StartsWith("169.254.") && !ips.Contains(ipStr))
                                ips.Add(ipStr);
                        }
                    }
                }
            }
            catch { }

            if (ips.Count == 0) ips.Add("127.0.0.1");
            return "电脑名: " + Environment.MachineName +
                   "\r\n局域网 IP: " + string.Join(" / ", ips.ToArray()) +
                   "\r\nUDP 端口: " + UDP_PORT;
        }

        private void SafeUi(Action action)
        {
            if (IsDisposed) return;
            try
            {
                if (InvokeRequired) BeginInvoke(action);
                else action();
            }
            catch { }
        }

        private void AppendLog(string msg)
        {
            string line = "[" + DateTime.Now.ToString("HH:mm:ss") + "] " + msg;
            if (logLines.Count >= MAX_LOG_LINES) logLines.Dequeue();
            logLines.Enqueue(line);
            logBox.Lines = logLines.ToArray();
            logBox.SelectionStart = logBox.TextLength;
            logBox.ScrollToCaret();
        }

        private static Panel CreateCard(int x, int y, int w, int h)
        {
            Panel p = new Panel();
            p.Location = new Point(x, y);
            p.Size = new Size(w, h);
            p.BackColor = CardColor;
            return p;
        }

        private static Button CreateButton(string text, int x, int y, int w, int h, Color bg, Color fg)
        {
            Button b = new Button();
            b.Text = text;
            b.Location = new Point(x, y);
            b.Size = new Size(w, h);
            b.FlatStyle = FlatStyle.Flat;
            b.FlatAppearance.BorderSize = 0;
            b.BackColor = bg;
            b.ForeColor = fg;
            b.Font = new Font("Microsoft YaHei UI", 9f, FontStyle.Bold);
            b.Cursor = Cursors.Hand;
            return b;
        }
    }

    internal static class Program
    {
        [STAThread]
        private static void Main(string[] args)
        {
            NativeMethods.SetProcessDPIAware();

            bool createdNew = false;
            Mutex mutex = null;
            try
            {
                mutex = new Mutex(true, "Global\\WatchGyroReceiver_SingleInstance", out createdNew);
            }
            catch
            {
                mutex = new Mutex(true, "WatchGyroReceiver_SingleInstance", out createdNew);
            }

            if (!createdNew)
            {
                MessageBox.Show("陀螺仪鼠标接收端已经在后台运行了，请查看屏幕右下角系统托盘图标。", "提示", MessageBoxButtons.OK, MessageBoxIcon.Information);
                return;
            }

            bool minimized = false;
            if (args != null)
            {
                for (int i = 0; i < args.Length; i++)
                {
                    if (args[i] == "--minimized") minimized = true;
                }
            }

            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            Application.Run(new ReceiverForm(minimized));

            if (mutex != null)
            {
                try { mutex.ReleaseMutex(); } catch { }
                mutex.Dispose();
            }
        }
    }
}
