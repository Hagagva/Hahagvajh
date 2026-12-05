import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';

class SettingsScreen extends StatefulWidget {
  const SettingsScreen({super.key});

  @override
  State<SettingsScreen> createState() => _SettingsScreenState();
}

class _SettingsScreenState extends State<SettingsScreen> {
  String _resolution = '960x544';
  String _frameskip = '0';
  bool _autoFrameskip = false;

  final Map<String, String> _resolutions = {
    '480x272': '1x PSP (أسرع أداء)',
    '960x544': '2x PSP (موصى به)',
    '1440x816': '3x PSP (دقة عالية)',
    '1920x1088': '4x PSP (Full HD)',
  };

  final Map<String, String> _frameskipOptions = {
    '0': 'معطل (0)',
    '1': 'تخطي إطار واحد (1)',
    '2': 'تخطي إطارين (2)',
    '3': 'تخطي 3 إطارات (3)',
  };

  @override
  void initState() {
    super.initState();
    _loadSettings();
  }

  Future<void> _loadSettings() async {
    final prefs = await SharedPreferences.getInstance();
    setState(() {
      _resolution = prefs.getString('ppsspp_resolution') ?? '960x544';
      _frameskip = prefs.getString('ppsspp_frameskip') ?? '0';
      _autoFrameskip = prefs.getBool('ppsspp_auto_frameskip') ?? false;
    });
  }

  Future<void> _saveSettings() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString('ppsspp_resolution', _resolution);
    await prefs.setString('ppsspp_frameskip', _frameskip);
    await prefs.setBool('ppsspp_auto_frameskip', _autoFrameskip);
  }

  @override
  Widget build(BuildContext context) {
    return Directionality(
      textDirection: TextDirection.rtl,
      child: Scaffold(
        appBar: AppBar(
          title: const Text('إعدادات الرسوميات والأداء'),
          backgroundColor: const Color(0xFF1A1D2D),
        ),
        body: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            const Text('دقة الرسوميات الداخلية (Resolution)', style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold)),
            const SizedBox(height: 8),
            DropdownButtonFormField<String>(
              value: _resolution,
              dropdownColor: const Color(0xFF1A1D2D),
              decoration: const InputDecoration(border: OutlineInputBorder()),
              items: _resolutions.entries.map((e) {
                return DropdownMenuItem(value: e.key, child: Text(e.value));
              }).toList(),
              onChanged: (val) {
                if (val == null) return;
                setState(() => _resolution = val);
                _saveSettings();
              },
            ),
            const SizedBox(height: 24),
            const Text('تخطي الإطارات (Frameskip)', style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold)),
            const SizedBox(height: 8),
            DropdownButtonFormField<String>(
              value: _frameskip,
              dropdownColor: const Color(0xFF1A1D2D),
              decoration: const InputDecoration(border: OutlineInputBorder()),
              items: _frameskipOptions.entries.map((e) {
                return DropdownMenuItem(value: e.key, child: Text(e.value));
              }).toList(),
              onChanged: (val) {
                if (val == null) return;
                setState(() => _frameskip = val);
                _saveSettings();
              },
            ),
            const SizedBox(height: 16),
            SwitchListTile(
              title: const Text('تخطي الإطارات التلقائي (Auto Frameskip)'),
              subtitle: const Text('يحافظ على سرعة اللعبة عند انخفاض FPS'),
              value: _autoFrameskip,
              onChanged: (val) {
                setState(() => _autoFrameskip = val);
                _saveSettings();
              },
            ),
          ],
        ),
      ),
    );
  }
}
