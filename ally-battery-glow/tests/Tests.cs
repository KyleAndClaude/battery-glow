using System;
using System.Drawing;
using System.Windows.Forms;
using AllyBatteryGlow;

static class Tests
{
    static int failures;

    static void Equal(string name, object expected, object actual)
    {
        bool ok = expected.Equals(actual);
        if (!ok) failures++;
        Console.WriteLine((ok ? "ok    " : "FAIL  ") + name + (ok ? "" : ": expected " + expected + ", got " + actual));
    }

    static string At(int percent)
    {
        return At(percent, new[] { 15, 50, 90 });
    }

    static string At(int percent, int[] levels)
    {
        Color c = Gradient.ColorFor(percent, new[] { Color.FromArgb(255, 0, 0), Color.FromArgb(255, 110, 0), Color.FromArgb(0, 255, 0) }, levels);
        return c.R + "," + c.G + "," + c.B;
    }

    // Counts set-ups over some seconds of normal checks.
    static int Setups(SetupTimer setup, ref DateTime t, int seconds)
    {
        int count = 0;
        for (int i = 0; i < seconds; i += 2)
        {
            t = t.AddSeconds(2);
            if (setup.Check(t)) return -1;
            if (!setup.Due(t)) continue;
            setup.Done(t);
            count++;
        }
        return count;
    }

    static void Sliders()
    {
        var levels = new[] { 15, 50, 90 };
        int changes = 0;
        var colours = new[] { Color.Red, Color.Orange, Color.Lime };
        using (var window = new LevelsWindow(colours, levels, delegate { changes++; }))
        {
            var bars = new System.Collections.Generic.List<TrackBar>(); // high, middle, low
            foreach (Control c in window.Controls) if (c is TrackBar) bars.Add((TrackBar)c);
            bars[2].Value = 6;
            Equal("slider sets level", 30, levels[0]);
            Equal("slider saves level", 30, Settings.Get("LowAt", 0));
            bars[2].Value = 20;
            Equal("low stops below middle", 45, levels[0]);
            Equal("slider shows where it stopped", 9, bars[2].Value);
            bars[0].Value = 1;
            Equal("high stops above middle", 55, levels[2]);
            bars[1].Value = 1;
            Equal("middle has no room", 50, levels[1]);
            Equal("one update per change", 3, changes);

            var boxes = new System.Collections.Generic.List<CheckBox>();
            foreach (Control c in window.Controls) if (c is CheckBox) boxes.Add((CheckBox)c);
            boxes[1].Checked = false;
            Equal("untick turns the light off", true, Gradient.IsOff(colours[1]));
            Equal("off is saved", true, Gradient.IsOff(Color.FromArgb(Settings.Get("Mid", -1))));
            boxes[1].Checked = true;
            Equal("tick brings the colour back", Color.Orange.ToArgb(), colours[1].ToArgb());
            Equal("one update per tick", 5, changes);
        }
    }

    [STAThread]
    static int Main()
    {
        Equal("0% is low", "255,0,0", At(0));
        Equal("15% is low", "255,0,0", At(15));
        Equal("50% is mid", "255,110,0", At(50));
        Equal("70% is halfway mid-high", "128,182,0", At(70));
        Equal("90% is high", "0,255,0", At(90));
        Equal("100% is high", "0,255,0", At(100));
        var custom = new[] { 30, 40, 60 };
        Equal("custom low", "255,0,0", At(30, custom));
        Equal("custom blend", "255,55,0", At(35, custom));
        Equal("custom middle", "255,110,0", At(40, custom));
        Equal("custom high", "0,255,0", At(60, custom));
        var amber = Color.FromArgb(255, 110, 0);
        var redOnly = new[] { Color.Red, Color.FromArgb(0, amber), Color.FromArgb(0, Color.Lime) };
        var normal = new[] { 15, 50, 90 };
        bool dark = true;
        for (int p = 16; p <= 100; p++) dark &= Gradient.IsOff(Gradient.ColorFor(p, redOnly, normal));
        Equal("red only: red at 15%", Color.Red, Gradient.ColorFor(15, redOnly, normal));
        Equal("red only: no light from 16% to 100%", true, dark);
        var noHigh = new[] { Color.Red, amber, Color.FromArgb(0, Color.Lime) };
        Equal("no high: middle colour up to 89%", amber, Gradient.ColorFor(89, noHigh, normal));
        Equal("no high: no light at 90%", true, Gradient.IsOff(Gradient.ColorFor(90, noHigh, normal)));
        // The sliders save real settings, so put the user's own values back afterwards.
        int low = Settings.Get("LowAt", 15), mid = Settings.Get("MidAt", 50), high = Settings.Get("HighAt", 90);
        int midColour = Settings.Get("Mid", Color.FromArgb(255, 110, 0).ToArgb());
        try { Sliders(); }
        finally { Settings.Put("LowAt", low); Settings.Put("MidAt", mid); Settings.Put("HighAt", high); Settings.Put("Mid", midColour); }
        Equal("dim 10%", Color.FromArgb(26, 10, 0), Gradient.Dim(Color.FromArgb(255, 100, 0), 10));
        Equal("static message", "5D-B3-00-00-01-02-03-EB-00-00-01-02-03", BitConverter.ToString(Aura.Static(Color.FromArgb(1, 2, 3))));
        Equal("handshake", "5D-41-53-55-53-20-54-65-63-68-2E-49-6E-63-2E", BitConverter.ToString(Aura.Handshake()));
        // Interfaces reported by a real ROG Xbox Ally X
        Equal("LED interface accepted", true, Aura.IsLedInterface(0xFF31, 0x79));
        Equal("other vendor interfaces rejected", false,
            Aura.IsLedInterface(0xFF31, 0x76) || Aura.IsLedInterface(0xFF31, 0x80) || Aura.IsLedInterface(0xFF82, 0xCF));
        Equal("rainbow message", "5D-B3-00-03-00-00-00-EB-00-00-00-00-00", BitConverter.ToString(Aura.SpinningRainbow()));
        Equal("brightness message", "5D-BA-C5-C4-03", BitConverter.ToString(Aura.Brightness(3)));
        Equal("rainbow levels", "3,2,1,1", Aura.LevelFor(100) + "," + Aura.LevelFor(60) + "," + Aura.LevelFor(30) + "," + Aura.LevelFor(10));
        Equal("charging", true, TrayApp.IsCharging(BatteryChargeStatus.High | BatteryChargeStatus.Charging));
        Equal("full or on battery is not charging", false, TrayApp.IsCharging(BatteryChargeStatus.High));
        Equal("unknown is not charging", false, TrayApp.IsCharging(BatteryChargeStatus.Unknown));

        // Standby: checks every 2 seconds, then a gap
        var setup = new SetupTimer();
        DateTime start = new DateTime(2026, 1, 1), t = start;
        Equal("first check is not a wake-up", false, setup.Check(t));
        Equal("set up at start", true, setup.Due(t));
        setup.Done(t);
        Equal("sent once a minute when awake", 5, Setups(setup, ref t, 300));
        t = t.AddHours(1);
        Equal("a gap counts as waking", true, setup.Check(t));
        Equal("set up at once after waking", true, setup.Due(t));
        setup.Done(t);
        Equal("repeated every 6 seconds while the controller settles", 4, Setups(setup, ref t, 30));
        Equal("then once a minute again", 5, Setups(setup, ref t, 300));
        setup.Woke(t);
        Equal("set up when Windows says it woke", true, setup.Due(t));
        return failures;
    }
}
