import 'dart:async';
import 'dart:io';

import 'package:bingo_player/src/features/game/application/live_game_transport.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test(
    'negotiates heartbeats, ignores heartbeat frames, and sends liveness pings',
    () async {
      final serverHeartbeatObserved = Completer<void>();
      final connectHeartbeatHeaderObserved = Completer<void>();
      final authorizationHeaderObserved = Completer<void>();
      late WebSocket peer;
      Timer? serverHeartbeat;
      final server = await _startServer((socket) {
        peer = socket;
        socket.listen((dynamic message) {
          final text = message.toString();
          if (text.startsWith('CONNECT\n')) {
            if (text.contains('heart-beat:40,40')) {
              connectHeartbeatHeaderObserved.complete();
            }
            if (text.contains('Authorization:Bearer test-token')) {
              authorizationHeaderObserved.complete();
            }
            socket.add('\nCONNECTED\nversion:1.2\nheart-beat:20,20\n\n\u0000');
            serverHeartbeat = Timer.periodic(
              const Duration(milliseconds: 10),
              (_) => socket.add('\n'),
            );
          } else if (text.trim().isEmpty &&
              !serverHeartbeatObserved.isCompleted) {
            serverHeartbeatObserved.complete();
          }
        });
      });
      final transport = StompLiveGameTransport(
        heartbeatOutgoing: const Duration(milliseconds: 40),
        heartbeatIncoming: const Duration(milliseconds: 40),
        // Keep this healthy-heartbeat test tolerant of CI scheduler pauses;
        // the next test separately verifies missed-heartbeat detection.
        heartbeatTimeoutMultiplier: 10,
        connectTimeout: const Duration(seconds: 2),
      );
      final errors = <Object>[];
      var disconnects = 0;
      addTearDown(() async {
        serverHeartbeat?.cancel();
        await transport.disconnect();
        await server.close();
      });

      await transport.connect(
        uri: server.uri,
        accessToken: 'test-token',
        sessionId: 42,
        onDraw: (_) {},
        onError: errors.add,
        onDisconnected: () => disconnects += 1,
      );
      await connectHeartbeatHeaderObserved.future.timeout(
        const Duration(seconds: 2),
      );
      await authorizationHeaderObserved.future.timeout(
        const Duration(seconds: 2),
      );
      await serverHeartbeatObserved.future.timeout(const Duration(seconds: 2));
      await Future<void>.delayed(const Duration(milliseconds: 120));

      expect(transport.isConnected, isTrue);
      expect(errors, isEmpty);
      expect(disconnects, 0);
      expect(peer.readyState, WebSocket.open);
    },
  );

  test('reports a missed server heartbeat as a transport failure', () async {
    final server = await _startServer((socket) {
      socket.listen((dynamic message) {
        if (message.toString().startsWith('CONNECT\n')) {
          socket.add('CONNECTED\nversion:1.2\nheart-beat:10,10\n\n\u0000');
        }
      });
    });
    final transport = StompLiveGameTransport(
      heartbeatOutgoing: const Duration(milliseconds: 30),
      heartbeatIncoming: const Duration(milliseconds: 30),
      connectTimeout: const Duration(seconds: 2),
    );
    final failed = Completer<Object>();
    addTearDown(() async {
      await transport.disconnect();
      await server.close();
    });

    await transport.connect(
      uri: server.uri,
      accessToken: 'test-token',
      sessionId: 42,
      onDraw: (_) {},
      onError: failed.complete,
      onDisconnected: () {},
    );

    final error = await failed.future.timeout(const Duration(seconds: 2));
    expect(error, isA<TimeoutException>());
    expect(transport.isConnected, isFalse);
  });

  test(
    'fails the pending connection when a subscription cannot be sent',
    () async {
      final server = await _startServer((socket) {
        socket.add('CONNECTED\nversion:1.2\nheart-beat:0,0\n\n\u0000');
      });
      final transport = StompLiveGameTransport(
        heartbeatOutgoing: Duration.zero,
        heartbeatIncoming: Duration.zero,
        connectTimeout: const Duration(seconds: 2),
        frameSender: (frame) {
          if (frame.startsWith('SUBSCRIBE\n')) {
            throw StateError('Subscription send failed');
          }
        },
      );
      final errors = <Object>[];
      addTearDown(() async {
        await transport.disconnect();
        await server.close();
      });

      await expectLater(
        transport.connect(
          uri: server.uri,
          accessToken: 'test-token',
          sessionId: 42,
          onDraw: (_) {},
          onError: errors.add,
          onDisconnected: () {},
        ),
        throwsA(isA<StateError>()),
      );

      expect(transport.isConnected, isFalse);
      expect(errors, isEmpty);
    },
  );

  test(
    'reports an idle remote disconnect so the controller can reconnect',
    () async {
      final peerReady = Completer<WebSocket>();
      final server = await _startServer((socket) {
        peerReady.complete(socket);
        socket.listen((dynamic message) {
          if (message.toString().startsWith('CONNECT\n')) {
            socket.add('CONNECTED\nversion:1.2\nheart-beat:0,0\n\n\u0000');
          }
        });
      });
      final transport = StompLiveGameTransport(
        heartbeatOutgoing: Duration.zero,
        heartbeatIncoming: Duration.zero,
        connectTimeout: const Duration(seconds: 2),
      );
      final disconnected = Completer<void>();
      addTearDown(() async {
        await transport.disconnect();
        await server.close();
      });

      await transport.connect(
        uri: server.uri,
        accessToken: 'test-token',
        sessionId: 42,
        onDraw: (_) {},
        onError: (error) => fail('Unexpected transport error: $error'),
        onDisconnected: disconnected.complete,
      );
      await (await peerReady.future).close();

      await disconnected.future.timeout(const Duration(seconds: 2));
      expect(transport.isConnected, isFalse);
    },
  );

  test('subscribes to session updates and reports status messages', () async {
    final subscriptionObserved = Completer<void>();
    final sessionChanged = Completer<void>();
    late WebSocket peer;
    final server = await _startServer((socket) {
      peer = socket;
      socket.listen((dynamic message) {
        final text = message.toString();
        if (text.startsWith('CONNECT\n')) {
          socket.add('CONNECTED\nversion:1.2\nheart-beat:0,0\n\n\u0000');
        } else if (text.contains('destination:/topic/sessions')) {
          subscriptionObserved.complete();
        }
      });
    });
    final transport = StompLiveGameTransport(
      heartbeatOutgoing: Duration.zero,
      heartbeatIncoming: Duration.zero,
      connectTimeout: const Duration(seconds: 2),
    );
    addTearDown(() async {
      await transport.disconnect();
      await server.close();
    });

    await transport.connectToSessionUpdates(
      uri: server.uri,
      accessToken: 'test-token',
      onSessionChanged: sessionChanged.complete,
      onError: (error) => fail('Unexpected transport error: $error'),
      onDisconnected: () {},
    );
    await subscriptionObserved.future.timeout(const Duration(seconds: 2));
    peer.add(
      'MESSAGE\ndestination:/topic/sessions\ncontent-type:application/json\n\n'
      '{"sessionId":42,"state":"STARTED"}\u0000',
    );

    await sessionChanged.future.timeout(const Duration(seconds: 2));
    expect(transport.isConnected, isTrue);
  });

  test('subscribes to the private notification destination and receives hints', () async {
    final subscriptionObserved = Completer<void>();
    final received = Completer<Map<String, dynamic>>();
    late WebSocket peer;
    final server = await _startServer((socket) {
      peer = socket;
      socket.listen((dynamic message) {
        final text = message.toString();
        if (text.startsWith('CONNECT\n')) {
          socket.add('CONNECTED\nversion:1.2\nheart-beat:0,0\n\n\u0000');
        } else if (text.contains('destination:/user/queue/notifications')) {
          subscriptionObserved.complete();
        }
      });
    });
    final transport = StompLiveGameTransport(
      heartbeatOutgoing: Duration.zero,
      heartbeatIncoming: Duration.zero,
      connectTimeout: const Duration(seconds: 2),
    );
    addTearDown(() async {
      await transport.disconnect();
      await server.close();
    });

    await transport.connectToNotifications(
      uri: server.uri,
      accessToken: 'test-token',
      onNotification: received.complete,
      onError: (error) => fail('Unexpected transport error: $error'),
      onDisconnected: () {},
    );
    await subscriptionObserved.future.timeout(const Duration(seconds: 2));
    peer.add(
      'MESSAGE\ndestination:/queue/notifications-user42\n'
      'content-type:application/json\n\n'
      '{"type":"NOTIFICATION_CREATED","notificationId":812,"unreadCount":3}\u0000',
    );

    expect(await received.future.timeout(const Duration(seconds: 2)), {
      'type': 'NOTIFICATION_CREATED',
      'notificationId': 812,
      'unreadCount': 3,
    });
  });

  test(
    'reports malformed draw messages through the transport error callback',
    () async {
      late WebSocket peer;
      final server = await _startServer((socket) {
        peer = socket;
        socket.listen((dynamic message) {
          if (message.toString().startsWith('CONNECT\n')) {
            socket.add('CONNECTED\nversion:1.2\nheart-beat:0,0\n\n\u0000');
          }
        });
      });
      final transport = StompLiveGameTransport(
        heartbeatOutgoing: Duration.zero,
        heartbeatIncoming: Duration.zero,
        connectTimeout: const Duration(seconds: 2),
      );
      final failed = Completer<Object>();
      addTearDown(() async {
        await transport.disconnect();
        await server.close();
      });

      await transport.connect(
        uri: server.uri,
        accessToken: 'test-token',
        sessionId: 42,
        onDraw: (_) {},
        onError: failed.complete,
        onDisconnected: () {},
      );
      peer.add(
        'MESSAGE\ndestination:/topic/session/42/draws\n'
        'content-type:application/json\n\nnot-json\u0000',
      );

      expect(
        await failed.future.timeout(const Duration(seconds: 2)),
        isA<FormatException>(),
      );
      expect(transport.isConnected, isFalse);
    },
  );
}

Future<_LocalWebSocketServer> _startServer(
  void Function(WebSocket socket) onConnection,
) async {
  final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
  server.listen((request) async {
    onConnection(await WebSocketTransformer.upgrade(request));
  });
  return _LocalWebSocketServer(server);
}

class _LocalWebSocketServer {
  const _LocalWebSocketServer(this._server);

  final HttpServer _server;

  Uri get uri =>
      Uri(scheme: 'ws', host: '127.0.0.1', port: _server.port, path: '/ws');

  Future<void> close() => _server.close(force: true);
}
