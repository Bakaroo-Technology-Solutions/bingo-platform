import 'package:bingo_player/src/core/parsing/json_bool.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('decodes JSON booleans and common numeric and string encodings', () {
    expect([true, 1, 1.0, 'true', ' 1 '].map((value) => jsonBool(value)), everyElement(isTrue));
    expect([false, 0, 0.0, 'false', ' 0 '].map((value) => jsonBool(value)), everyElement(isFalse));
  });

  test('unknown optional values remain null and required values use fallback', () {
    expect(jsonBoolOrNull('yes'), isNull);
    expect(jsonBool('yes'), isFalse);
    expect(jsonBool('yes', fallback: true), isTrue);
  });
}
