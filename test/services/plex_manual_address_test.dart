import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:plezy/services/plex_auth_service.dart';

void main() {
  PlexServer makeServer(List<PlexConnection> connections) => PlexServer(
    name: 'Fixture',
    clientIdentifier: 'fixture-id',
    accessToken: 'fixture-only-token',
    connections: connections,
    owned: true,
  );

  test('manual addresses allow private HTTP and normal HTTPS, not credentials or public HTTP', () {
    for (final input in [
      'http://100.64.0.2:32400',
      'http://192.168.0.2:32400',
      'http://[fd7a:115c:a1e0::2]:32400',
      'https://plex.example.com',
    ]) {
      expect(PlexServer.parseManualAddress(' $input/ ')?.toString(), input);
    }
    for (final input in [
      '100.64.0.2:32400',
      'http://public.example.com:32400',
      'https://user:pass@plex.example.com',
      'https://plex.example.com/web',
      'https://plex.example.com/?token=secret',
      'https://plex.example.com/#test',
      'https://plex.example.com:65536',
      'file:///tmp/example',
    ]) {
      expect(PlexServer.parseManualAddress(input), isNull, reason: input);
    }
  });

  test('bare private IP normalizes to the default port without broadening cleartext rules', () {
    expect(PlexServer.parseManualAddressInput('100.64.0.2').toString(), 'http://100.64.0.2:32400');
    expect(PlexServer.parseManualAddressInput('192.168.1.5:12345').toString(), 'http://192.168.1.5:12345');
    expect(PlexServer.parseManualAddressInput('fd7a:115c:a1e0::2').toString(), 'http://[fd7a:115c:a1e0::2]:32400');
    expect(PlexServer.parseManualAddressInput('8.8.8.8'), isNull);
    expect(PlexServer.parseManualAddressInput('100.64.0.2:bogus'), isNull);
    expect(PlexServer.parseManualAddressInput('user@100.64.0.2'), isNull);
  });

  test('server check is unauthenticated, rejects redirects and checks machine identity', () async {
    final server = makeServer([]);
    final address = PlexServer.parseManualAddress('http://100.64.0.2:32400')!;
    final good = MockClient((request) async {
      expect(request.url, address.replace(path: '/identity'));
      expect(request.followRedirects, isFalse);
      expect(request.headers.keys.map((key) => key.toLowerCase()), isNot(contains('x-plex-token')));
      return http.Response('<MediaContainer machineIdentifier="fixture-id"/>', 200);
    });
    addTearDown(good.close);
    expect(await server.verifyManualAddress(address, client: good), isTrue);

    for (final response in [
      http.Response('<MediaContainer machineIdentifier="another-server"/>', 200),
      http.Response('<html />', 200),
      http.Response('', 302, headers: {'location': 'https://other.example.com'}),
    ]) {
      final bad = MockClient((_) async => response);
      expect(await server.verifyManualAddress(address, client: bad), isFalse);
      bad.close();
    }
  });

  test('identity probe accepts Plex XML and JSON and reports failures without secrets', () async {
    final address = Uri.parse('http://100.64.0.2:32400');
    for (final body in [
      '<?xml version="1.0" encoding="UTF-8"?>\n'
          '<MediaContainer size="0" apiVersion="1.2.5" claimed="1" machineIdentifier="fixture-id" version="1.43.6"/>',
      '{"MediaContainer":{"size":0,"machineIdentifier":"fixture-id"}}',
    ]) {
      final transport = MockClient((_) async => http.Response(body, 200));
      final probe = await PlexServer.probeManualAddress(address, client: transport);
      expect(probe.status, PlexIdentityStatus.found);
      expect(probe.serverId, 'fixture-id');
      transport.close();
    }
    final redirect = MockClient((_) async => http.Response('', 302, headers: {'location': 'https://example.com'}));
    final probe = await PlexServer.probeManualAddress(address, client: redirect);
    expect(probe.serverId, isNull);
    expect(probe.diagnosticCode, 'HTTP 302');
    redirect.close();
    final unavailable = MockClient((_) async => throw const SocketException('private address not reachable'));
    expect((await PlexServer.probeManualAddress(address, client: unavailable)).diagnosticCode, 'networkError');
    unavailable.close();
  });

  test('manual routing uses only the pinned server and ignores an automatic candidate', () async {
    final serverSocket = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    addTearDown(() => serverSocket.close(force: true));
    final automaticSocket = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    addTearDown(() => automaticSocket.close(force: true));
    var automaticRequests = 0;
    automaticSocket.listen((request) async {
      automaticRequests++;
      request.response.statusCode = 404;
      await request.response.close();
    });

    var selectedId = 'fixture-id';
    final requestPaths = <String>[];
    serverSocket.listen((request) async {
      requestPaths.add(request.uri.path);
      if (request.uri.path == '/identity') {
        expect(request.headers.value('x-plex-token'), isNull);
        request.response.headers.contentType = ContentType('application', 'xml');
        request.response.write('<MediaContainer machineIdentifier="$selectedId"/>');
      } else {
        expect(request.headers.value('x-plex-token'), 'fixture-only-token');
        request.response.headers.contentType = ContentType.json;
        request.response.write('{"MediaContainer":{"transcoderVideo":false}}');
      }
      await request.response.close();
    });

    final automaticUrl = 'http://127.0.0.1:${automaticSocket.port}';
    final pinned = Uri.parse('http://127.0.0.1:${serverSocket.port}');
    final server = makeServer([
      PlexConnection(
        protocol: 'http',
        address: '127.0.0.1',
        port: automaticSocket.port,
        uri: automaticUrl,
        local: true,
        relay: false,
        ipv6: false,
      ),
    ]);

    expect(server.prioritizedEndpointUrls(preferredFirst: automaticUrl), contains(automaticUrl));
    final connections = await server.findWorkingManualConnection(pinned).toList();
    expect(connections.map((connection) => connection.uri), [pinned.toString()]);
    expect(requestPaths, ['/identity', '/']);

    selectedId = 'another-server';
    requestPaths.clear();
    expect(await server.findWorkingManualConnection(pinned).toList(), isEmpty);
    expect(requestPaths, ['/identity']);
    expect(automaticRequests, 0);
  });
}
