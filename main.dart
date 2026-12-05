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

class PspEmulatorApp extends StatelessWidget {
  const PspEmulatorApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'محاكي PSP',
      debugShowCheckedModeBanner: false,
      theme: ThemeData.dark().copyWith(
        scaffoldBackgroundColor: const Color(0xFF12121A),
        appBarTheme: const AppBarTheme(
          backgroundColor: Color(0xFF1C1C28),
          elevation: 0,
        ),
        colorScheme: const ColorScheme.dark(
          primary: Color(0xFF4A90E2),
          secondary: Color(0xFF4CAF50),
        ),
      ),
      builder: (context, child) {
        return Directionality(
          textDirection: TextDirection.rtl,
          child: child!,
        );
      },
      home: const GameLibraryScreen(),
    );
  }
}

class GameItem {
  final String name;
  final String path;
  final int size;
  final bool isExternal;

  GameItem({
    required this.name,
    required this.path,
    required this.size,
    required this.isExternal,
  });

  String get extension {
    final dot = name.lastIndexOf('.');
    if (dot == -1) return 'ISO';
    return name.substring(dot + 1).toUpperCase();
  }

  String get formattedSize {
    if (size >= 1024 * 1024 * 1024) {
      return '${(size / (1024 * 1024 * 1024)).toStringAsFixed(2)} GB';
    } else if (size >= 1024 * 1024) {
      return '${(size / (1024 * 1024)).toStringAsFixed(1)} MB';
    } else if (size >= 1024) {
      return '${(size / 1024).toStringAsFixed(1)} KB';
    }
    return '$size B';
  }
}

class GameLibraryScreen extends StatefulWidget {
  const GameLibraryScreen({super.key});

  @override
  State<GameLibraryScreen> createState() => _GameLibraryScreenState();
}

class _GameLibraryScreenState extends State<GameLibraryScreen> {
  static const _channel = MethodChannel('com.example.psp_app/emulator');
  static const _supportedExts = ['.iso', '.cso', '.chd', '.pbp', '.elf', '.prx'];

  List<GameItem> _games = [];
  Set<String> _favorites = {};
  String _searchQuery = '';
  bool _showFavoritesOnly = false;
  bool _isLoading = true;
  bool _isExtracting = false;

  @override
  void initState() {
    super.initState();
    _loadGames();
  }

  Future<Directory> _getInternalGamesDir() async {
    final appDir = await getApplicationDocumentsDirectory();
    final gamesDir = Directory('${appDir.parent.path}/files/games');
    if (!await gamesDir.exists()) {
      await gamesDir.create(recursive: true);
    }
    return gamesDir;
  }

  Future<void> _loadGames() async {
    setState(() => _isLoading = true);
    final List<GameItem> loaded = [];
    final prefs = await SharedPreferences.getInstance();
    final savedFavs = prefs.getStringList('favorite_games') ?? [];

    try {
      final gamesDir = await _getInternalGamesDir();
      await for (final entity in gamesDir.list(recursive: true)) {
        if (entity is File) {
          final lower = entity.path.toLowerCase();
          if (_supportedExts.any((ext) => lower.endsWith(ext))) {
            final stat = await entity.stat();
            loaded.add(GameItem(
              name: entity.uri.pathSegments.last,
              path: entity.path,
              size: stat.size,
              isExternal: false,
            ));
          }
        }
      }
    } catch (_) {}

    try {
      final folders = prefs.getStringList('saf_folders') ?? [];
      for (final uri in folders) {
        try {
          final result = await _channel.invokeMethod<List<dynamic>>(
            'scanFolder',
            {'uri': uri},
          );
          if (result != null) {
            for (final item in result) {
              final map = Map<String, dynamic>.from(item as Map);
              loaded.add(GameItem(
                name: map['name']?.toString() ?? 'لعبة',
                path: map['path']?.toString() ?? '',
                size: (map['size'] as num?)?.toInt() ?? 0,
                isExternal: true,
              ));
            }
          }
        } catch (_) {}
      }
    } catch (_) {}

    loaded.sort((a, b) => a.name.toLowerCase().compareTo(b.name.toLowerCase()));

    if (mounted) {
      setState(() {
        _games = loaded;
        _favorites = savedFavs.toSet();
        _isLoading = false;
      });
    }
  }

  Future<void> _toggleFavorite(String path) async {
    final prefs = await SharedPreferences.getInstance();
    setState(() {
      if (_favorites.contains(path)) {
        _favorites.remove(path);
      } else {
        _favorites.add(path);
      }
    });
    await prefs.setStringList('favorite_games', _favorites.toList());
  }

  List<GameItem> get _filteredGames {
    return _games.where((g) {
      if (_showFavoritesOnly && !_favorites.contains(g.path)) return false;
      if (_searchQuery.isNotEmpty &&
          !g.name.toLowerCase().contains(_searchQuery.toLowerCase())) {
        return false;
      }
      return true;
    }).toList();
  }

  Future<void> _pickExternalFolder() async {
    try {
      final uri = await _channel.invokeMethod<String>('pickFolder');
      if (uri != null && uri.isNotEmpty) {
        final prefs = await SharedPreferences.getInstance();
        final folders = prefs.getStringList('saf_folders') ?? [];
        if (!folders.contains(uri)) {
          folders.add(uri);
          await prefs.setStringList('saf_folders', folders);
        }
        await _loadGames();
      }
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('تعذر إضافة المجلد: $e')),
        );
      }
    }
  }

  Future<void> _pickAndExtractArchive() async {
    final picked = await FilePicker.platform.pickFiles(
      type: FileType.custom,
      allowedExtensions: ['zip', '7z', 'rar'],
    );

    if (picked == null || picked.files.single.path == null) return;

    final filePath = picked.files.single.path!;
    final lowerPath = filePath.toLowerCase();

    setState(() => _isExtracting = true);

    try {
      if (lowerPath.endsWith('.zip')) {
        final gamesDir = await _getInternalGamesDir();
        await ZipFile.extractToDirectory(
          zipFile: File(filePath),
          destinationDir: gamesDir,
        );
      } else if (lowerPath.endsWith('.7z') || lowerPath.endsWith('.rar')) {
        await _channel.invokeMethod('extractArchive', {'path': filePath});
      }

      await _loadGames();
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('تم فك ضغط اللعبة وإضافتها للمكتبة بنجاح')),
        );
      }
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('فشل فك الضغط: $e')),
        );
      }
    } finally {
      if (mounted) {
        setState(() => _isExtracting = false);
      }
    }
  }

  Future<void> _launchGame(GameItem game) async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final resolution = prefs.getString('ppsspp_resolution') ?? '960x544';
      final frameskip = prefs.getString('ppsspp_frameskip') ?? '0';
      final autoFrameskip = prefs.getString('ppsspp_auto_frameskip') ?? 'disabled';
      final cheats = prefs.getString('ppsspp_cheats') ?? 'disabled';
      final touchOpacity = prefs.getDouble('touch_opacity') ?? 0.5;
      final touchScale = prefs.getDouble('touch_scale') ?? 1.0;

      await _channel.invokeMethod('launchGame', {
        'path': game.path,
        'resolution': resolution,
        'frameskip': frameskip,
        'autoFrameskip': autoFrameskip,
        'cheats': cheats,
        'touchOpacity': touchOpacity,
        'touchScale': touchScale,
      });
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('تعذر تشغيل اللعبة: $e')),
        );
      }
    }
  }

  Future<void> _deleteInternalGame(GameItem game) async {
    final confirm = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('حذف اللعبة'),
        content: Text('هل تريد حذف "${game.name}" من ذاكرة التطبيق؟'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('إلغاء'),
          ),
          TextButton(
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('حذف', style: TextStyle(color: Colors.red)),
          ),
        ],
      ),
    );

    if (confirm == true) {
      try {
        final file = File(game.path);
        if (await file.exists()) {
          await file.delete();
        }
        await _loadGames();
      } catch (e) {
        if (mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            SnackBar(content: Text('فشل الحذف: $e')),
          );
        }
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final visibleGames = _filteredGames;

    return Scaffold(
      appBar: AppBar(
        title: const Text('مكتبة ألعاب PSP'),
        actions: [
          IconButton(
            icon: Icon(
              _showFavoritesOnly ? Icons.star : Icons.star_border,
              color: _showFavoritesOnly ? Colors.amber : Colors.white,
            ),
            tooltip: 'المفضلة',
            onPressed: () => setState(() => _showFavoritesOnly = !_showFavoritesOnly),
          ),
          IconButton(
            icon: const Icon(Icons.create_new_folder_outlined),
            tooltip: 'إضافة مجلد ألعاب',
            onPressed: _pickExternalFolder,
          ),
          IconButton(
            icon: const Icon(Icons.refresh),
            tooltip: 'تحديث',
            onPressed: _loadGames,
          ),
          IconButton(
            icon: const Icon(Icons.settings),
            tooltip: 'الإعدادات',
            onPressed: () {
              Navigator.push(
                context,
                MaterialPageRoute(builder: (_) => const SettingsScreen()),
              );
            },
          ),
        ],
      ),
      body: Column(
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(12, 10, 12, 6),
            child: TextField(
              onChanged: (val) => setState(() => _searchQuery = val),
              decoration: InputDecoration(
                hintText: 'ابحث عن لعبة...',
                prefixIcon: const Icon(Icons.search),
                filled: true,
                fillColor: const Color(0xFF1E1E2C),
                contentPadding: const EdgeInsets.symmetric(vertical: 0, horizontal: 16),
                border: OutlineInputBorder(
                  borderRadius: BorderRadius.circular(14),
                  borderSide: BorderSide.none,
                ),
              ),
            ),
          ),
          Expanded(
            child: _isLoading
                ? const Center(child: CircularProgressIndicator())
                : visibleGames.isEmpty
                    ? Center(
                        child: Padding(
                          padding: const EdgeInsets.all(24.0),
                          child: Text(
                            _showFavoritesOnly
                                ? 'لا توجد ألعاب في المفضلة بعد.'
                                : 'لا توجد ألعاب بعد.\nأضف مجلد ألعاب من الأعلى أو فك ضغط ملف من الزر بالأسفل.',
                            textAlign: TextAlign.center,
                            style: const TextStyle(fontSize: 16, color: Colors.white70),
                          ),
                        ),
                      )
                    : ListView.builder(
                        padding: const EdgeInsets.fromLTRB(12, 6, 12, 90),
                        itemCount: visibleGames.length,
                        itemBuilder: (context, index) {
                          final game = visibleGames[index];
                          final isFav = _favorites.contains(game.path);
                          return Card(
                            color: const Color(0xFF1E1E2C),
                            margin: const EdgeInsets.only(bottom: 10),
                            shape: RoundedRectangleBorder(
                              borderRadius: BorderRadius.circular(14),
                            ),
                            child: ListTile(
                              contentPadding: const EdgeInsets.symmetric(
                                horizontal: 14,
                                vertical: 8,
                              ),
                              leading: CircleAvatar(
                                backgroundColor: const Color(0xFF2196F3),
                                child: Text(
                                  game.extension,
                                  style: const TextStyle(
                                    fontSize: 11,
                                    fontWeight: FontWeight.bold,
                                    color: Colors.white,
                                  ),
                                ),
                              ),
                              title: Text(
                                game.name,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: const TextStyle(fontWeight: FontWeight.bold),
                              ),
                              subtitle: Padding(
                                padding: const EdgeInsets.only(top: 4),
                                child: Text(
                                  '${game.formattedSize} • ${game.isExternal ? "مجلد خارجي" : "ذاكرة التطبيق"}',
                                  style: const TextStyle(color: Colors.white70),
                                ),
                              ),
                              trailing: Row(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  IconButton(
                                    icon: Icon(
                                      isFav ? Icons.star : Icons.star_border,
                                      color: isFav ? Colors.amber : Colors.white54,
                                    ),
                                    onPressed: () => _toggleFavorite(game.path),
                                  ),
                                  if (!game.isExternal)
                                    IconButton(
                                      icon: const Icon(Icons.delete_outline, color: Colors.redAccent),
                                      onPressed: () => _deleteInternalGame(game),
                                    ),
                                  IconButton(
                                    icon: const Icon(Icons.play_arrow, color: Colors.greenAccent, size: 30),
                                    onPressed: () => _launchGame(game),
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
        onPressed: _isExtracting ? null : _pickAndExtractArchive,
        backgroundColor: const Color(0xFF2196F3),
        icon: _isExtracting
            ? const SizedBox(
                width: 20,
                height: 20,
                child: CircularProgressIndicator(strokeWidth: 2, color: Colors.white),
              )
            : const Icon(Icons.folder_zip),
        label: Text(_isExtracting ? 'جاري فك الضغط...' : 'فك ضغط ZIP / 7z / RAR'),
      ),
    );
  }
}
