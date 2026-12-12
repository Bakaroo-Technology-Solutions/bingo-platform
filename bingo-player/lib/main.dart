import 'package:bingo_player/src/app.dart';
import 'package:bingo_player/src/core/errors/app_error_handlers.dart';
import 'package:flutter/material.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  installAppErrorHandlers();
  runApp(const BingoApp());
}
