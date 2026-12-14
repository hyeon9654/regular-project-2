import 'package:flutter/material.dart';
import 'api/client.dart';
import 'data/session.dart';
import 'main.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  joinExample = true;
  Session.joined = true;
  runApp(const FinkApp());
}
