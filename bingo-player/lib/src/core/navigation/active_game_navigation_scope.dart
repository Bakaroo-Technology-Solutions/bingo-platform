import 'package:flutter/widgets.dart';

class ActiveGameNavigationScope extends InheritedWidget {
  const ActiveGameNavigationScope({
    super.key,
    required this.onActiveGameChanged,
    required super.child,
  });

  final ValueChanged<bool> onActiveGameChanged;

  static ActiveGameNavigationScope? maybeOf(BuildContext context) =>
      context.getInheritedWidgetOfExactType<ActiveGameNavigationScope>();

  @override
  bool updateShouldNotify(ActiveGameNavigationScope oldWidget) =>
      onActiveGameChanged != oldWidget.onActiveGameChanged;
}
