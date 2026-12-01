import 'dart:convert';
import 'dart:io';

import 'package:cryptography/cryptography.dart';

Future<void> main(List<String> args) async {
  final publicKey = Platform.environment['SPARKLE_PUBLIC_KEY'];
  if (args.length != 2 || publicKey == null || publicKey.isEmpty) {
    stderr.writeln('Usage: set SPARKLE_PUBLIC_KEY and pass the update file and its base64 Ed25519 signature.');
    exitCode = 2;
    return;
  }

  final signature = Signature(
    base64Decode(args[1]),
    publicKey: SimplePublicKey(base64Decode(publicKey), type: KeyPairType.ed25519),
  );
  final update = await File(args[0]).readAsBytes();
  if (!await Ed25519().verify(update, signature: signature)) {
    stderr.writeln('The update signature does not match SPARKLE_PUBLIC_KEY.');
    exitCode = 1;
  }
}
