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
  bool _cheatsEnabled = false;
  double _touchOpacity = 0.5;
  double _touchScale = 1.0;

  final List> _resolutions = [
    {'label': '1x PSP (480x272) - أسرع أداء', 'value': '480x272'},
    {'label': '2x PSP (960x544) - متوازن', 'value': '960x544'},
    {'label': '3x PSP (1440x816) - دقة عالية', 'value': '1440x816'},
    {'label': '4x Full HD (1920x1088) - للأجهزة القوية', 'value': '1920x1088'},
  ];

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
      _autoFrameskip = (prefs.getString('ppsspp_auto_frameskip') ?? 'disabled') == 'enabled';
      _cheatsEnabled = (prefs.getString('ppsspp_cheats') ?? 'disabled') == 'enabled';
      _touchOpacity = prefs.getDouble('touch_opacity') ?? 0.5;
      _touchScale = prefs.getDouble('touch_scale') ?? 1.0;
    });
  }

  Future<void> _saveSettings() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString('ppsspp_resolution', _resolution);
    await prefs.setString('ppsspp_frameskip', _frameskip);
    await prefs.setString('ppsspp_auto_frameskip', _autoFrameskip ? 'enabled' : 'disabled');
    await prefs.setString('ppsspp_cheats', _cheatsEnabled ? 'enabled' : 'disabled');
    await prefs.setDouble('touch_opacity', _touchOpacity);
    await prefs.setDouble('touch_scale', _touchScale);

    if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('تم حفظ الإعدادات بنجاح')),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('إعدادات المحاكي'),
        actions: [
          IconButton(
            icon: const Icon(Icons.save),
            tooltip: 'حفظ',
            onPressed: _saveSettings,
          ),
        ],
      ),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          const Text(
            'الرسوميات والأداء',
            style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold, color: Color(0xFF4A90E2)),
          ),
          const SizedBox(height: 10),
          Card(
            color: const Color(0xFF1E1E2C),
            child: Padding(
              padding: const EdgeInsets.all(12),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text('دقة الرسوميات الداخلية'),
                  DropdownButton<String>(
                    value: _resolution,
                    isExpanded: true,
                    dropdownColor: const Color(0xFF1E1E2C),
                    items: _resolutions
                        .map((r) => DropdownMenuItem(
                              value: r['value'],
                              child: Text(r['label']!),
                            ))
                        .toList(),
                    onChanged: (val) {
                      if (val != null) setState(() => _resolution = val);
                    },
                  ),
                  const Divider(),
                  const Text('تخطي الإطارات (Frameskip)'),
                  DropdownButton<String>(
                    value: _frameskip,
                    isExpanded: true,
                    dropdownColor: const Color(0xFF1E1E2C),
                    items: const [
                      DropdownMenuItem(value: '0', child: Text('0 (بدون تخطي)')),
                      DropdownMenuItem(value: '1', child: Text('1 (تخطي خفيف)')),
                      DropdownMenuItem(value: '2', child: Text('2 (تخطي متوسط)')),
                      DropdownMenuItem(value: '3', child: Text('3 (تخطي عالي للألعاب الثقيلة)')),
                    ],
                    onChanged: (val) {
                      if (val != null) setState(() => _frameskip = val);
                    },
                  ),
                  SwitchListTile(
                    contentPadding: EdgeInsets.zero,
                    title: const Text('تخطي الإطارات التلقائي'),
                    value: _autoFrameskip,
                    onChanged: (val) => setState(() => _autoFrameskip = val),
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 18),
          const Text(
            'أزرار اللمس والشفرات',
            style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold, color: Color(0xFF4A90E2)),
          ),
          const SizedBox(height: 10),
          Card(
            color: const Color(0xFF1E1E2C),
            child: Padding(
              padding: const EdgeInsets.all(12),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text('شفافية أزرار اللمس: ${(_touchOpacity * 100).round()}%'),
                  Slider(
                    value: _touchOpacity,
                    min: 0.15,
                    max: 1.0,
                    divisions: 17,
                    onChanged: (val) => setState(() => _touchOpacity = val),
                  ),
                  const Divider(),
                  Text('حجم أزرار اللمس: ${(_touchScale * 100).round()}%'),
                  Slider(
                    value: _touchScale,
                    min: 0.7,
                    max: 1.4,
                    divisions: 14,
                    onChanged: (val) => setState(() => _touchScale = val),
                  ),
                  const Divider(),
                  SwitchListTile(
                    contentPadding: EdgeInsets.zero,
                    title: const Text('تفعيل الشفرات (CWCheat)'),
                    subtitle: const Text('يسمح بتشغيل ملفات الغش داخل الألعاب'),
                    value: _cheatsEnabled,
                    onChanged: (val) => setState(() => _cheatsEnabled = val),
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 20),
          ElevatedButton.icon(
            onPressed: _saveSettings,
            icon: const Icon(Icons.check),
            label: const Text('حفظ الإعدادات'),
            style: ElevatedButton.styleFrom(
              padding: const EdgeInsets.symmetric(vertical: 14),
            ),
          ),
        ],
      ),
    );
  }
}
