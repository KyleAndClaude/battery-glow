// Ally Battery Glow: colours the ROG Ally thumbstick LEDs by battery percentage.
// Written in C# 5 so build.bat can use the compiler that ships with Windows.
using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Windows.Forms;
using Microsoft.Win32;
using Microsoft.Win32.SafeHandles;

namespace AllyBatteryGlow
{
    static class Program
    {
        [STAThread]
        static void Main()
        {
            bool first;
            using (var mutex = new Mutex(true, "AllyBatteryGlow", out first))
            {
                if (!first) return;
                Application.EnableVisualStyles();
                Application.Run(new TrayApp());
            }
        }
    }

    // ---- Battery percentage -> colour ------------------------------------

    static class Gradient
    {
        // Colours and levels are both { low, middle, high }. Levels must rise. Low covers its level and below, high
        // its level and above, and middle everything in between. Colours fade into each other, but never into "off".
        public static Color ColorFor(int percent, Color[] colours, int[] levels)
        {
            if (percent <= levels[0]) return colours[0];
            if (percent >= levels[2]) return colours[2];
            int from = percent < levels[1] ? 0 : 1;
            if (IsOff(colours[from]) || IsOff(colours[from + 1])) return colours[1];
            return Mix(colours[from], colours[from + 1],
                (percent - levels[from]) / (double)(levels[from + 1] - levels[from]));
        }

        // A see-through colour means no light. It keeps its red, green and blue for when it is switched on again.
        public static bool IsOff(Color c) { return c.A == 0; }

        // Keeps a level at least gap away from its neighbours, and within 0 to 100.
        public static int AllowedLevel(int index, int wanted, int[] levels, int gap)
        {
            int least = index == 0 ? gap : levels[index - 1] + gap;
            int most = index == 2 ? 100 : levels[index + 1] - gap;
            return Math.Max(least, Math.Min(most, wanted));
        }

        public static Color Dim(Color c, int brightnessPercent)
        {
            return Mix(Color.Black, c, brightnessPercent / 100.0);
        }

        static Color Mix(Color a, Color b, double t)
        {
            return Color.FromArgb(
                (int)Math.Round(a.R + (b.R - a.R) * t),
                (int)Math.Round(a.G + (b.G - a.G) * t),
                (int)Math.Round(a.B + (b.B - a.B) * t));
        }
    }

    // ---- ASUS Aura messages (same ones G-Helper and Handheld Daemon use) --

    static class Aura
    {
        public const byte ReportId = 0x5D;

        public static readonly byte[] Set = { ReportId, 0xB5 };
        public static readonly byte[] Apply = { ReportId, 0xB4 };

        // Hardware brightness level: 0 (off) to 3 (full).
        public static byte[] Brightness(byte level)
        {
            return new byte[] { ReportId, 0xBA, 0xC5, 0xC4, level };
        }

        // The spinning rainbow runs on the controller, so it needs no further messages.
        public static byte[] SpinningRainbow()
        {
            // report, command, zone (0 = all), mode (3 = rainbow), R, G, B, speed (EB = medium), direction...
            return new byte[] { ReportId, 0xB3, 0, 3, 0, 0, 0, 0xEB, 0, 0, 0, 0, 0 };
        }

        // The rainbow has no colour to dim, so use the nearest hardware level instead.
        public static byte LevelFor(int brightnessPercent)
        {
            return (byte)(brightnessPercent > 80 ? 3 : brightnessPercent > 45 ? 2 : 1);
        }

        // The vendor-defined HID collection that carries report 5D.
        public static bool IsLedInterface(int usagePage, int usage)
        {
            return usagePage == 0xFF31 && usage == 0x79;
        }

        public static byte[] Handshake()
        {
            byte[] text = Encoding.ASCII.GetBytes("ASUS Tech.Inc.");
            var msg = new byte[text.Length + 1];
            msg[0] = ReportId;
            text.CopyTo(msg, 1);
            return msg;
        }

        public static byte[] Static(Color c)
        {
            // report, command, zone (0 = all), mode (0 = static), R, G, B, speed, direction...
            return new byte[] { ReportId, 0xB3, 0, 0, c.R, c.G, c.B, 0xEB, 0, 0, c.R, c.G, c.B };
        }
    }

    // ---- LED device --------------------------------------------------------

    static class Leds
    {
        // 1B4C: Ally X and Xbox Ally family. 1ABE: original Ally.
        static readonly string[] KnownIds = { "vid_0b05&pid_1b4c", "vid_0b05&pid_1abe" };

        // Returns true if at least one LED interface accepted the effect.
        // Pass a brightness level only when it has to change.
        public static bool Show(byte[] effect, byte? level, bool initialise)
        {
            var messages = new List<byte[]>();
            if (initialise) messages.Add(Aura.Handshake());
            if (level.HasValue) messages.Add(Aura.Brightness(level.Value));
            messages.Add(effect);
            messages.Add(Aura.Set);
            messages.Add(Aura.Apply);

            bool any = false;
            foreach (string path in DevicePaths())
            {
                if (!IsKnown(path)) continue;
                try { any |= Send(path, messages); }
                catch (Exception e) { Log.Write("Send failed: " + e.Message); }
            }
            return any;
        }

        static bool IsKnown(string path)
        {
            foreach (string id in KnownIds)
                if (path.IndexOf(id, StringComparison.OrdinalIgnoreCase) >= 0) return true;
            return false;
        }

        static bool Send(string path, List<byte[]> messages)
        {
            using (SafeFileHandle h = Open(path))
            {
                if (h.IsInvalid) return false;
                Caps caps = Caps.Read(h);
                if (caps == null || !caps.HasAura) return false;

                bool ok = true;
                foreach (byte[] msg in messages) ok &= SendOne(h, caps, msg);
                return ok;
            }
        }

        static bool SendOne(SafeFileHandle h, Caps caps, byte[] msg)
        {
            if (caps.OutputLength >= msg.Length)
            {
                byte[] buffer = Pad(msg, caps.OutputLength);
                int written;
                if (Native.WriteFile(h, buffer, buffer.Length, out written, IntPtr.Zero)) return true;
            }
            if (caps.FeatureLength >= msg.Length)
            {
                byte[] buffer = Pad(msg, caps.FeatureLength);
                if (Native.HidD_SetFeature(h, buffer, buffer.Length)) return true;
            }
            int error = Marshal.GetLastWin32Error();
            Log.Write("Write of command " + msg[1].ToString("X2") + " failed, error " + error);
            return false;
        }

        static byte[] Pad(byte[] msg, int length)
        {
            var buffer = new byte[length];
            msg.CopyTo(buffer, 0);
            return buffer;
        }

        static SafeFileHandle Open(string path)
        {
            const uint readWrite = 0xC0000000, shareReadWrite = 3, openExisting = 3;
            return Native.CreateFile(path, readWrite, shareReadWrite, IntPtr.Zero, openExisting, 0, IntPtr.Zero);
        }

        static string[] DevicePaths()
        {
            Guid hid;
            Native.HidD_GetHidGuid(out hid);
            int length;
            if (Native.CM_Get_Device_Interface_List_Size(out length, ref hid, null, 0) != 0) return new string[0];
            var buffer = new char[length];
            if (Native.CM_Get_Device_Interface_List(ref hid, null, buffer, length, 0) != 0) return new string[0];
            return new string(buffer).Split(new[] { '\0' }, StringSplitOptions.RemoveEmptyEntries);
        }

        // Writes every ASUS HID interface to the log, to diagnose an unrecognised device.
        public static void LogDevices()
        {
            int count = 0;
            foreach (string path in DevicePaths())
            {
                if (path.IndexOf("vid_0b05", StringComparison.OrdinalIgnoreCase) < 0) continue;
                count++;
                using (SafeFileHandle h = Open(path))
                {
                    Caps caps = h.IsInvalid ? null : Caps.Read(h);
                    Log.Write(path + (caps == null ? "  (cannot open)" : "  " + caps));
                }
            }
            Log.Write("ASUS HID interfaces found: " + count);
        }

        class Caps
        {
            public int UsagePage, Usage, OutputLength, FeatureLength;
            public bool HasAura;
            readonly List<byte> reports = new List<byte>();

            public static Caps Read(SafeFileHandle h)
            {
                IntPtr data;
                if (!Native.HidD_GetPreparsedData(h, out data)) return null;
                try
                {
                    var raw = new ushort[32]; // HIDP_CAPS
                    if (Native.HidP_GetCaps(data, raw) != Native.HidpSuccess) return null;
                    var caps = new Caps();
                    caps.Usage = raw[0];
                    caps.UsagePage = raw[1];
                    caps.OutputLength = raw[3];
                    caps.FeatureLength = raw[4];
                    const int output = 1, feature = 2;
                    // Array-style reports are listed as "buttons", so look at both kinds.
                    caps.AddReports(data, output, raw[26], true);
                    caps.AddReports(data, output, raw[27], false);
                    caps.AddReports(data, feature, raw[29], true);
                    caps.AddReports(data, feature, raw[30], false);
                    caps.HasAura = Aura.IsLedInterface(caps.UsagePage, caps.Usage) || caps.reports.Contains(Aura.ReportId);
                    return caps;
                }
                finally { Native.HidD_FreePreparsedData(data); }
            }

            void AddReports(IntPtr data, int type, ushort count, bool buttons)
            {
                if (count == 0) return;
                const int size = 72; // both HIDP_BUTTON_CAPS and HIDP_VALUE_CAPS; ReportID is at offset 2
                var raw = new byte[count * size];
                int result = buttons
                    ? Native.HidP_GetButtonCaps(type, raw, ref count, data)
                    : Native.HidP_GetValueCaps(type, raw, ref count, data);
                if (result != Native.HidpSuccess) return;
                for (int i = 0; i < count; i++)
                    if (!reports.Contains(raw[i * size + 2])) reports.Add(raw[i * size + 2]);
            }

            public override string ToString()
            {
                return string.Format("usage={0:X4}:{1:X4} out={2} feature={3} reports={4} aura={5}",
                    UsagePage, Usage, OutputLength, FeatureLength,
                    BitConverter.ToString(reports.ToArray()), HasAura);
            }
        }
    }

    static class Native
    {
        public const int HidpSuccess = 0x00110000;

        [DllImport("kernel32.dll", EntryPoint = "CreateFileW", CharSet = CharSet.Unicode, SetLastError = true)]
        public static extern SafeFileHandle CreateFile(string name, uint access, uint share, IntPtr security, uint disposition, uint flags, IntPtr template);
        [DllImport("kernel32.dll", SetLastError = true)]
        public static extern bool WriteFile(SafeFileHandle h, byte[] buffer, int length, out int written, IntPtr overlapped);

        [DllImport("hid.dll")]
        public static extern void HidD_GetHidGuid(out Guid guid);
        [DllImport("hid.dll", SetLastError = true)]
        [return: MarshalAs(UnmanagedType.U1)]
        public static extern bool HidD_SetFeature(SafeFileHandle h, byte[] buffer, int length);
        [DllImport("hid.dll")]
        [return: MarshalAs(UnmanagedType.U1)]
        public static extern bool HidD_GetPreparsedData(SafeFileHandle h, out IntPtr data);
        [DllImport("hid.dll")]
        [return: MarshalAs(UnmanagedType.U1)]
        public static extern bool HidD_FreePreparsedData(IntPtr data);
        [DllImport("hid.dll")]
        public static extern int HidP_GetCaps(IntPtr data, [Out] ushort[] caps);
        [DllImport("hid.dll")]
        public static extern int HidP_GetValueCaps(int type, [Out] byte[] caps, ref ushort count, IntPtr data);

        [DllImport("hid.dll")]
        public static extern int HidP_GetButtonCaps(int type, [Out] byte[] caps, ref ushort count, IntPtr data);

        [DllImport("cfgmgr32.dll", EntryPoint = "CM_Get_Device_Interface_List_SizeW", CharSet = CharSet.Unicode)]
        public static extern int CM_Get_Device_Interface_List_Size(out int length, ref Guid guid, string deviceId, int flags);
        [DllImport("cfgmgr32.dll", EntryPoint = "CM_Get_Device_Interface_ListW", CharSet = CharSet.Unicode)]
        public static extern int CM_Get_Device_Interface_List(ref Guid guid, string deviceId, [Out] char[] buffer, int length, int flags);

        [DllImport("user32.dll")]
        public static extern bool DestroyIcon(IntPtr icon);
    }

    // ---- Settings and log ----------------------------------------------------

    static class Settings
    {
        const string AppKey = @"Software\AllyBatteryGlow";
        const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";

        public static int Get(string name, int fallback)
        {
            using (RegistryKey key = Registry.CurrentUser.OpenSubKey(AppKey))
            {
                object value = key == null ? null : key.GetValue(name);
                return value is int ? (int)value : fallback;
            }
        }

        public static void Put(string name, int value)
        {
            using (RegistryKey key = Registry.CurrentUser.CreateSubKey(AppKey))
                key.SetValue(name, value, RegistryValueKind.DWord);
        }

        public static bool StartWithWindows
        {
            get
            {
                using (RegistryKey key = Registry.CurrentUser.OpenSubKey(RunKey))
                    return key != null && key.GetValue("AllyBatteryGlow") != null;
            }
            set
            {
                using (RegistryKey key = Registry.CurrentUser.CreateSubKey(RunKey))
                {
                    if (value) key.SetValue("AllyBatteryGlow", "\"" + Application.ExecutablePath + "\"");
                    else key.DeleteValue("AllyBatteryGlow", false);
                }
            }
        }
    }

    static class Log
    {
        public static readonly string FilePath = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "AllyBatteryGlow.log");
        static string last;

        public static void Write(string line)
        {
            if (line == last) return; // do not fill the disk with a repeating error
            last = line;
            try
            {
                var file = new FileInfo(FilePath);
                if (file.Exists && file.Length > 200000) file.Delete();
                File.AppendAllText(FilePath, DateTime.Now.ToString("s") + "  " + line + Environment.NewLine);
            }
            catch (IOException) { }
            catch (UnauthorizedAccessException) { }
        }
    }

    // ---- When to set the lights up again -----------------------------------------

    // The LED controller forgets its set-up over standby, and Windows does not always tell apps that it woke. So a gap
    // between checks counts as waking too, and every timed resend repeats the whole set-up in case both are missed.
    class SetupTimer
    {
        static readonly TimeSpan Gap = TimeSpan.FromSeconds(15);     // checks normally come every 2 seconds
        static readonly TimeSpan Settling = TimeSpan.FromSeconds(30); // the controller can take a while to wake
        static readonly TimeSpan WhileSettling = TimeSpan.FromSeconds(5), Normally = TimeSpan.FromMinutes(1);

        DateTime lastCheck, lastSetup, settledAt;

        // Call on every check. Returns true if the device seems to have been asleep since the last one.
        public bool Check(DateTime now)
        {
            bool slept = lastCheck != DateTime.MinValue && now - lastCheck > Gap;
            lastCheck = now;
            if (slept) Woke(now);
            return slept;
        }

        public void Woke(DateTime now)
        {
            settledAt = now + Settling;
            lastSetup = DateTime.MinValue;
        }

        public bool Due(DateTime now)
        {
            return now - lastSetup >= (now < settledAt ? WhileSettling : Normally);
        }

        public void Done(DateTime now) { lastSetup = now; }
    }

    // ---- Colours and levels window ---------------------------------------------

    class LevelsWindow : Form
    {
        static readonly string[] Names = { "Low", "Middle", "High" };
        static readonly string[] ColourKeys = { "Low", "Mid", "High" }, LevelKeys = { "LowAt", "MidAt", "HighAt" };
        static readonly string[] Suffixes = { "% and below", "%", "% and above" };
        const int Step = 5; // percent per slider notch

        readonly Color[] colours;
        readonly int[] levels;
        readonly Action changed;

        public LevelsWindow(Color[] colours, int[] levels, Action changed)
        {
            this.colours = colours;
            this.levels = levels;
            this.changed = changed;
            Text = "Ally Battery Glow";
            Font = new Font("Segoe UI", 11);
            FormBorderStyle = FormBorderStyle.FixedDialog;
            MaximizeBox = MinimizeBox = false;
            StartPosition = FormStartPosition.CenterScreen;
            ClientSize = new Size(700, 236);

            var help = new Label();
            help.Text = "Untick a colour for no light. Tap it to change it. Slide to set its battery level.";
            help.SetBounds(16, 14, 670, 28);
            Controls.Add(help);
            for (int i = 0; i < 3; i++) AddRow(2 - i, 50 + i * 60);
        }

        void AddRow(int index, int top)
        {
            var lit = new CheckBox();
            lit.SetBounds(20, top, 28, 44);
            lit.Checked = !Gradient.IsOff(colours[index]);
            lit.AccessibleName = Names[index] + " light on";

            var button = new Button();
            button.Text = Names[index];
            button.FlatStyle = FlatStyle.Flat;
            button.SetBounds(52, top, 130, 44);
            Colour(button, colours[index]);
            button.Click += delegate { PickColour(index, button, lit); };
            lit.CheckedChanged += delegate
            {
                SetColour(index, button, Color.FromArgb(lit.Checked ? 255 : 0, colours[index]));
            };

            var value = new Label();
            value.TextAlign = ContentAlignment.MiddleLeft;
            value.SetBounds(548, top, 140, 44);
            value.Text = levels[index] + Suffixes[index];

            var slider = new TrackBar();
            slider.AutoSize = false;
            slider.Minimum = 1;
            slider.Maximum = 100 / Step;
            slider.LargeChange = 1;
            slider.Value = Math.Max(1, Math.Min(slider.Maximum, levels[index] / Step));
            slider.AccessibleName = Names[index] + " battery level";
            slider.SetBounds(192, top, 348, 44);
            slider.ValueChanged += delegate
            {
                int level = Gradient.AllowedLevel(index, slider.Value * Step, levels, Step);
                if (level != slider.Value * Step)
                {
                    slider.Value = level / Step; // stopped by a neighbour; this calls back with the allowed level
                    return;
                }
                if (level == levels[index]) return;
                levels[index] = level;
                value.Text = level + Suffixes[index];
                Settings.Put(LevelKeys[index], level);
                changed();
            };

            Controls.Add(lit);
            Controls.Add(button);
            Controls.Add(slider);
            Controls.Add(value);
        }

        void PickColour(int index, Button button, CheckBox lit)
        {
            Color picked;
            using (var dialog = new ColorDialog())
            {
                dialog.FullOpen = true;
                dialog.Color = Color.FromArgb(255, colours[index]);
                if (dialog.ShowDialog(this) != DialogResult.OK) return;
                picked = dialog.Color;
            }
            SetColour(index, button, picked);
            lit.Checked = true;
        }

        void SetColour(int index, Button button, Color colour)
        {
            if (colours[index] == colour) return;
            colours[index] = colour;
            Colour(button, colour);
            Settings.Put(ColourKeys[index], colours[index].ToArgb());
            changed();
        }

        static void Colour(Button button, Color colour)
        {
            string name = button.Text.Replace(": off", "");
            if (Gradient.IsOff(colour))
            {
                button.Text = name + ": off";
                button.BackColor = SystemColors.Control;
                button.ForeColor = SystemColors.ControlText;
                return;
            }
            button.Text = name;
            button.BackColor = colour;
            button.ForeColor = colour.GetBrightness() > 0.6 || colour.G > 140 ? Color.Black : Color.White;
        }
    }

    // ---- Tray icon -------------------------------------------------------------

    class TrayApp : ApplicationContext
    {
        const int PollMs = 2000, SweepMs = 100;

        readonly NotifyIcon tray = new NotifyIcon();
        readonly System.Windows.Forms.Timer timer = new System.Windows.Forms.Timer();
        readonly ToolStripMenuItem status = new ToolStripMenuItem("Starting...");
        readonly ToolStripMenuItem pause = new ToolStripMenuItem("Pause");
        readonly ToolStripMenuItem rainbow = new ToolStripMenuItem("Rainbow while charging");

        // Both { low, middle, high }. LevelsWindow edits these arrays in place.
        readonly Color[] colours =
        {
            Color.FromArgb(Settings.Get("Low", Color.FromArgb(255, 0, 0).ToArgb())),
            Color.FromArgb(Settings.Get("Mid", Color.FromArgb(255, 110, 0).ToArgb())),
            Color.FromArgb(Settings.Get("High", Color.FromArgb(0, 255, 0).ToArgb()))
        };
        readonly int[] levels = { Settings.Get("LowAt", 15), Settings.Get("MidAt", 50), Settings.Get("HighAt", 90) };
        LevelsWindow window;
        int brightness = Settings.Get("Brightness", 100);

        string lastSent;
        byte lastLevel;
        readonly SetupTimer setup = new SetupTimer();
        volatile bool resumed;
        bool connected, connectedLogged, devicesLogged;
        int sweep = -1; // percentage shown by "Test colours", or -1 when not testing
        Icon icon;
        Color? iconColor;

        public TrayApp()
        {
            var menu = new ContextMenuStrip();
            status.Enabled = false;
            pause.CheckOnClick = true;
            pause.CheckedChanged += delegate { Refresh(); };

            rainbow.CheckOnClick = true;
            rainbow.Checked = Settings.Get("Rainbow", 1) != 0;
            rainbow.CheckedChanged += delegate { Settings.Put("Rainbow", rainbow.Checked ? 1 : 0); Refresh(); };

            var brightnessMenu = new ToolStripMenuItem("Brightness");
            foreach (int level in new[] { 100, 60, 30, 10 }) brightnessMenu.DropDownItems.Add(BrightnessItem(level, brightnessMenu));

            var startup = new ToolStripMenuItem("Start with Windows");
            startup.Checked = Settings.StartWithWindows;
            startup.Click += delegate
            {
                Settings.StartWithWindows = !startup.Checked;
                startup.Checked = Settings.StartWithWindows;
            };

            menu.Items.Add(status);
            menu.Items.Add(new ToolStripSeparator());
            menu.Items.Add("Test colours", null, delegate { sweep = 100; timer.Interval = SweepMs; });
            menu.Items.Add("Colours and levels...", null, delegate { ShowLevels(); });
            menu.Items.Add(brightnessMenu);
            menu.Items.Add(rainbow);
            menu.Items.Add(pause);
            menu.Items.Add(startup);
            menu.Items.Add(new ToolStripSeparator());
            menu.Items.Add("Quit", null, delegate { ExitThread(); });

            tray.ContextMenuStrip = menu;
            tray.Visible = true;

            SystemEvents.PowerModeChanged += OnPowerModeChanged;
            timer.Interval = PollMs;
            timer.Tick += delegate { Tick(); };
            timer.Start();
            Refresh();
        }

        ToolStripMenuItem BrightnessItem(int level, ToolStripMenuItem parent)
        {
            var item = new ToolStripMenuItem(level + "%");
            item.Checked = level == brightness;
            item.Click += delegate
            {
                brightness = level;
                Settings.Put("Brightness", level);
                foreach (ToolStripMenuItem other in parent.DropDownItems) other.Checked = other == item;
                Refresh();
            };
            return item;
        }

        void ShowLevels()
        {
            if (window == null || window.IsDisposed) window = new LevelsWindow(colours, levels, Refresh);
            window.Show();
            window.Activate();
        }

        void OnPowerModeChanged(object sender, PowerModeChangedEventArgs e)
        {
            if (e.Mode == PowerModes.Resume) resumed = true; // handled on the next tick
        }

        void Refresh()
        {
            lastSent = null;
            Tick();
        }

        void Tick()
        {
            DateTime now = DateTime.UtcNow;
            bool gap = setup.Check(now);
            if (gap || resumed)
            {
                Log.Write("Woke from standby (" + (resumed ? "told by Windows" : "noticed a gap") + "), setting the LEDs up again");
                resumed = false;
                setup.Woke(now);
            }

            PowerStatus power = SystemInformation.PowerStatus;
            int percent = (int)Math.Round(power.BatteryLifePercent * 100);
            bool known = percent >= 0 && percent <= 100; // Windows reports 255 when unknown

            bool testing = sweep >= 0;
            if (testing)
            {
                percent = sweep;
                known = true;
                sweep -= 2;
                if (sweep < 0) timer.Interval = PollMs;
            }

            if (!known) { Display("Battery level unavailable", Color.Gray); return; }

            Color color = Gradient.ColorFor(percent, colours, levels);
            // False when plugged in but full or held at a charge limit.
            bool charging = !testing && IsCharging(power.BatteryChargeStatus);
            string text = "Battery " + percent + "%" + (charging ? ", charging" : "");
            if (pause.Checked && !testing) { Display(text + " (paused)", Color.Gray); return; }

            bool spin = charging && rainbow.Checked;
            bool off = !spin && Gradient.IsOff(color);
            byte[] effect = spin ? Aura.SpinningRainbow() : Aura.Static(off ? Color.Black : Gradient.Dim(color, brightness));
            byte level = spin ? Aura.LevelFor(brightness) : (byte)(off ? 0 : 3);
            if (off) text += ", lights off";
            if (Gradient.IsOff(color)) color = Color.DimGray; // for the tray icon
            bool full = !connected || lastSent == null || setup.Due(now);
            if (full || lastSent != BitConverter.ToString(effect)) Send(effect, level, full);
            if (full && connected) setup.Done(now);

            Display(connected ? text : text + " - LEDs not found", color);
        }

        public static bool IsCharging(BatteryChargeStatus status)
        {
            // "Unknown" has every bit set, so rule it out first.
            return status != BatteryChargeStatus.Unknown && (status & BatteryChargeStatus.Charging) != 0;
        }

        // A full send repeats the controller set-up and brightness, not only the colour.
        void Send(byte[] effect, byte level, bool full)
        {
            try
            {
                bool setLevel = full || level != lastLevel;
                connected = Leds.Show(effect, setLevel ? level : (byte?)null, full);
                if (connected && !connectedLogged)
                {
                    connectedLogged = true;
                    Log.Write("LEDs connected, colour sent");
                }
                if (!connected && !devicesLogged)
                {
                    devicesLogged = true;
                    Leds.LogDevices();
                }
            }
            catch (Exception e)
            {
                connected = false;
                Log.Write(e.ToString());
            }
            lastSent = BitConverter.ToString(effect);
            lastLevel = level;
        }

        void Display(string text, Color color)
        {
            if (status.Text == text && iconColor == color) return;
            iconColor = color;
            status.Text = text;
            tray.Text = text;
            Icon old = icon;
            icon = DrawIcon(color);
            tray.Icon = icon;
            if (old != null) old.Dispose();
        }

        static Icon DrawIcon(Color color)
        {
            using (var bitmap = new Bitmap(32, 32))
            {
                using (Graphics g = Graphics.FromImage(bitmap))
                using (var pen = new Pen(color, 7))
                {
                    g.SmoothingMode = System.Drawing.Drawing2D.SmoothingMode.AntiAlias;
                    g.DrawEllipse(pen, 5, 5, 21, 21);
                }
                IntPtr handle = bitmap.GetHicon();
                try { using (Icon temp = Icon.FromHandle(handle)) return (Icon)temp.Clone(); }
                finally { Native.DestroyIcon(handle); }
            }
        }

        protected override void ExitThreadCore()
        {
            SystemEvents.PowerModeChanged -= OnPowerModeChanged;
            timer.Stop();
            tray.Visible = false;
            tray.Dispose();
            base.ExitThreadCore();
        }
    }
}
