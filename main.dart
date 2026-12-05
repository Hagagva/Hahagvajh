import 'dart:io';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:file_picker/file_picker.dart';
import 'package:flutter_archive/flutter_archive.dart';
import 'package:path_provider/path_provider.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'settings_screen.dart';

void main() {
  runApp(const PspEmulatorApp());
}

class GameItem {
  final String name;
  final String pathOrUri;
  final int sizeBytes;
  final bool isSaf;

  GameItem({
    required this.name,
    required this.pathOrUri,
    required this.sizeBytes,
    required this.isSaf,
  });

  String get extension => name.split('.').last.toUpperCase();
}

class PspEmulatorApp extends StatelessWidget {
  const PspEmulatorApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'محاكي PSP',
      debugShowCheckedModeBanner: false,
      theme: ThemeData.dark().copyWith(
        scaffoldBackgroundColor: const Color(0xFF0F111A),
        colorScheme: const ColorScheme.dark(primary: Color(0xFF3B82F6)),
      ),
      home: const Directionality(
        textDirection: TextDirection.rtl,
        child: GamesLibraryScreen(),
      ),
    );
  }
}

class GamesLibraryScreen extends StatefulWidget {
  const GamesLibraryScreen({super.key});

  @override
  State<GamesLibraryScreen> createState() => _GamesLibraryScreenState();
}

class _GamesLibraryScreenState extends State<GamesLibraryScreen> {
  static const _channel = MethodChannel('com.example.psp_app/emulator');
  static const _safFoldersKey = 'saf_folders';

  List<GameItem> _games = [];
  bool _isLoading = true;
  bool _isExtracting = false;
  double _extractProgress = 0.0;
  String _statusMessage = '';

  @override
  void initState() {
    super.initState();
    _loadGames();
  }

  Future<Directory> _getGamesDir() async {
    final appDir = await getApplicationDocumentsDirectory();
    final gamesDir = Directory('${appDir.path}/psp_games');
    if (!gamesDir.existsSync()) {
      gamesDir.createSync(recursive: true);
    }
    return gamesDir;
  }

  Future<void> _loadGames() async {
    setState(() => _isLoading = true);
    final combined = <GameItem>[];
    final seenKeys = <String>{};

    // 1. الألعاب المستخرجة داخل مجلد التطبيق
    final gamesDir = await _getGamesDir();
    final localFiles = gamesDir
        .listSync(recursive: true)
        .whereType<File>()
        .where((f) {
          final lower = f.path.toLowerCase();
          return lower.endsWith('.iso') || lower.endsWith('.cso');
        });

    for (final file in localFiles) {
      if (seenKeys.add(file.path)) {
        combined.add(GameItem(
          name: file.path.split(Platform.pathSeparator).last,
          pathOrUri: file.path,
          sizeBytes: file.lengthSync(),
          isSaf: false,
        ));
      }
    }

    // 2. الألعاب القادمة من مجلدات SAF
    final prefs = await SharedPreferences.getInstance();
    final safFolders = prefs.getStringList(_safFoldersKey) ?? [];

    for (final treeUri in safFolders) {
      try {
        final List<dynamic> items = await _channel.invokeMethod(
          'listSafGames',
          {'treeUri': treeUri},
        );
        for (final raw in items) {
          final map = Map<String, String>.from(raw);
          final uri = map['uri'] ?? '';
          if (uri.isNotEmpty && seenKeys.add(uri)) {
            combined.add(GameItem(
              name: map['name'] ?? 'لعبة غير معروفة',
              pathOrUri: uri,
              sizeBytes: int.tryParse(map['size'] ?? '0') ?? 0,
              isSaf: true,
            ));
          }
        }
      } on PlatformException {
        // تجاهل المجلد إذا أُلغيت صلاحيته أو حُذف
      }
    }

    combined.sort((a, b) => a.name.toLowerCase().compareTo(b.name.toLowerCase()));

    if (mounted) {
      setState(() {
        _games = combined;
        _isLoading = false;
      });
    }
  }

  Future<void> _pickSafFolder() async {
    try {
      final String? treeUri = await _channel.invokeMethod('pickSafFolder');
      if (treeUri == null) return;

      final prefs = await SharedPreferences.getInstance();
      final folders = prefs.getStringList(_safFoldersKey) ?? [];
      if (!folders.contains(treeUri)) {
        folders.add(treeUri);
        await prefs.setStringList(_safFoldersKey, folders);
      }

      await _loadGames();
      _showSnackBar('تمت إضافة المجلد وتحديث المكتبة');
    } on PlatformException catch (e) {
      _showSnackBar('تعذر فتح المجلد: ${e.message}');
    }
  }

  Future<void> _pickAndExtractZip() async {
    final result = await FilePicker.platform.pickFiles(
      type: FileType.custom,
      allowedExtensions: ['zip'],
    );
    if (result == null || result.files.single.path == null) return;

    final gamesDir = await _getGamesDir();
    setState(() {
      _isExtracting = true;
      _extractProgress = 0.0;
      _statusMessage = 'جاري فك ضغط اللعبة...';
    });

    try {
      await ZipFile.extractToDirectory(
        zipFile: File(result.files.single.path!),
        destinationDir: gamesDir,
        onExtracting: (zipEntry, progress) {
          setState(() => _extractProgress = progress / 100.0);
          return ZipFileOperation.includeItem;
        },
      );
      await _loadGames();
      _showSnackBar('تم فك الضغط وإضافة اللعبة للمكتبة');
    } catch (e) {
      _showSnackBar('فشل فك الضغط: $e');
    } finally {
      if (mounted) setState(() => _isExtracting = false);
    }
  }

  Future<void> _launchGame(GameItem game) async {
    final prefs = await SharedPreferences.getInstance();
    final resolution = prefs.getString('ppsspp_resolution') ?? '960x544';
    final frameskip = prefs.getString('ppsspp_frameskip') ?? '0';
    final autoFrameskip = (prefs.getBool('ppsspp_auto_frameskip') ?? false)
        ? 'enabled'
        : 'disabled';

    try {
      await _channel.invokeMethod('launchGame', {
        'romPath': game.pathOrUri,
        'resolution': resolution,
        'frameskip': frameskip,
        'autoFrameskip': autoFrameskip,
      });
    } on PlatformException catch (e) {
      _showSnackBar('تعذر تشغيل اللعبة: ${e.message}');
    }
  }

  Future<void> _deleteLocalGame(GameItem game) async {
    if (game.isSaf) {
      _showSnackBar('هذه اللعبة موجودة في مجلد خارجي (SAF) ولا يمكن حذفها من هنا');
      return;
    }
    final file = File(game.pathOrUri);
    if (file.existsSync()) {
      await file.delete();
      await _loadGames();
      _showSnackBar('تم حذف اللعبة المستخرجة');
    }
  }

  String _formatSize(int bytes) {
    final mb = bytes / (1024 * 1024);
    return mb >= 1024
        ? '${(mb / 1024).toStringAsFixed(2)} GB'
        : '${mb.toStringAsFixed(1)} MB';
  }

  void _showSnackBar(String msg) {
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(msg)));
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('مكتبة ألعاب PSP'),
        backgroundColor: const Color(0xFF1A1D2D),
        actions: [
          IconButton(
            icon: const Icon(Icons.create_new_folder_outlined),
            onPressed: _isExtracting ? null : _pickSafFolder,
            tooltip: 'إضافة مجلد ألعاب (SAF)',
          ),
          IconButton(
            icon: const Icon(Icons.refresh),
            onPressed: _isExtracting ? null : _loadGames,
            tooltip: 'تحديث المكتبة',
          ),
          IconButton(
            icon: const Icon(Icons.settings),
            onPressed: () => Navigator.push(
              context,
              MaterialPageRoute(builder: (_) => const SettingsScreen()),
            ),
            tooltip: 'الإعدادات',
          ),
        ],
      ),
      body: Column(
        children: [
          if (_isExtracting)
            Container(
              padding: const EdgeInsets.all(16),
              color: const Color(0xFF1E293B),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(_statusMessage, style: const TextStyle(fontWeight: FontWeight.bold)),
                  const SizedBox(height: 8),
                  LinearProgressIndicator(
                    value: _extractProgress > 0 ? _extractProgress : null,
                    minHeight: 8,
                    borderRadius: BorderRadius.circular(4),
                  ),
                  const SizedBox(height: 4),
                  Text('${(_extractProgress * 100).toStringAsFixed(0)}%'),
                ],
              ),
            ),
          Expanded(
            child: _isLoading
                ? const Center(child: CircularProgressIndicator())
                : _games.isEmpty
                    ? const Center(
                        child: Text(
                          'لا توجد ألعاب بعد.\nأضف مجلد ألعاب من الأعلى أو فك ضغط ملف ZIP من الزر بالأسفل.',
                          textAlign: TextAlign.center,
                          style: TextStyle(color: Colors.grey, fontSize: 15),
                        ),
                      )
                    : ListView.builder(
                        padding: const EdgeInsets.all(12),
                        itemCount: _games.length,
                        itemBuilder: (context, index) {
                          final game = _games[index];
                          return Card(
                            color: const Color(0xFF1A1D2D),
                            margin: const EdgeInsets.only(bottom: 10),
                            child: ListTile(
                              leading: CircleAvatar(
                                backgroundColor: game.extension == 'ISO'
                                    ? Colors.blue
                                    : Colors.purple,
                                child: Text(
                                  game.extension,
                                  style: const TextStyle(fontSize: 11, color: Colors.white),
                                ),
                              ),
                              title: Text(
                                game.name,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                              ),
                              subtitle: Text(
                                '${_formatSize(game.sizeBytes)} • ${game.isSaf ? "مجلد خارجي" : "مستخرجة"}',
                              ),
                              trailing: Row(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  IconButton(
                                    icon: const Icon(Icons.play_arrow, color: Colors.greenAccent, size: 30),
                                    onPressed: () => _launchGame(game),
                                    tooltip: 'تشغيل',
                                  ),
                                  if (!game.isSaf)
                                    IconButton(
                                      icon: const Icon(Icons.delete_outline, color: Colors.redAccent),
                                      onPressed: () => _deleteLocalGame(game),
                                      tooltip: 'حذف',
                                    ),
                                ],
                              ),
                              onTap: () => _launchGame(game),
                            ),
                          );
                        },
                      ),
          ),
        ],
      ),
      floatingActionButton: FloatingActionButton.extended(
        onPressed: _isExtracting ? null : _pickAndExtractZip,
        icon: const Icon(Icons.folder_zip_outlined),
        label: const Text('فك ضغط ZIP'),
      ),
    );
  }
}
