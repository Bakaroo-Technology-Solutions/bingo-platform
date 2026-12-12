import 'package:flutter/material.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';

class SectionCard extends StatelessWidget {
  const SectionCard({super.key, required this.child, this.padding});

  final Widget child;
  final EdgeInsetsGeometry? padding;

  @override
  Widget build(BuildContext context) {
    return Card(
      child: Padding(
        padding: padding ?? const EdgeInsets.all(PlayerSpacing.lg),
        child: child,
      ),
    );
  }
}
