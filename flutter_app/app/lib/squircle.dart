import 'dart:math' as math;
import 'package:flutter/widgets.dart';

/// Continuous-corner (squircle) outline ported from OpenRenderBox
/// RoundedRect.cpp (corner cubes 0.0749114/0.16906/0.372824/0.631494 and
/// edge coefficients derived from 1.528665/1.08849/0.868407).
/// The floating navigation dock keeps prism_ui's own shape.
Path buildSquirclePath(Rect rect, double requested, {double requestedY = double.nan}) {
  final w = rect.width, h = rect.height;
  final rx = math.min(requested, math.min(w, h) * 0.5).clamp(0.0, double.infinity);
  final ry = (requestedY.isNaN ? rx : math.min(requestedY, math.min(w, h) * 0.5)).clamp(0.0, double.infinity);
  if (rx <= 0 || ry <= 0 || w <= 0 || h <= 0) return Path()..addRect(rect);

  // One edge coefficient set (start, control1, control2) for an edge of length L
  // with the two adjacent corner radii a and b.
  List<double> edge(double L, double a, double b) {
    final sum = a + b;
    if (sum <= 0 || L >= sum * 1.528665) {
      return const [1.528665, 1.08849, 0.868407];
    }
    final ratio = ((L - sum) / (sum * 0.528664947)).clamp(0.0, 1.0);
    return [
      1.0 + ratio * 0.528664947,
      0.96 + ratio * 0.128490031,
      0.82 + ratio * 0.0484070182,
    ];
  }

  final edges = [
    edge(w, rx, rx), // top
    edge(h, ry, ry), // right
    edge(w, rx, rx), // bottom
    edge(h, ry, ry), // left
  ];
  // corners: 0 top-left, 1 top-right, 2 bottom-right, 3 bottom-left
  final origins = [
    Offset(rect.left, rect.top),
    Offset(rect.right, rect.top),
    Offset(rect.right, rect.bottom),
    Offset(rect.left, rect.bottom),
  ];
  const incoming = [Offset(0, 1), Offset(-1, 0), Offset(0, -1), Offset(1, 0)];
  const outgoing = [Offset(1, 0), Offset(0, 1), Offset(-1, 0), Offset(0, -1)];

  Offset pt(int c, double u, double v) {
    final ri = incoming[c].dx == 0 ? ry : rx;
    final ro = outgoing[c].dx == 0 ? ry : rx;
    return origins[c] + incoming[c] * (u * ri) + outgoing[c] * (v * ro);
  }

  final path = Path();
  // Start at the right edge midpoint, then walk clockwise: BR, BL, TL, TR.
  path.moveTo(rect.right, rect.top + ry + (h - 2 * ry) * 0.5);
  const small = 0.0749114, large = 0.631494, m1 = 0.16906, m2 = 0.372824;
  for (var turn = 0; turn < 4; turn++) {
    final c = (turn + 2) % 4;
    final before = edges[(c + 3) % 4];
    final after = edges[c];
    final start = pt(c, before[0], 0);
    path.lineTo(start.dx, start.dy);
    void curve(double u1, double v1, double u2, double v2, double u3, double v3) {
      final p = pt(c, u1, v1), q = pt(c, u2, v2), e = pt(c, u3, v3);
      path.cubicTo(p.dx, p.dy, q.dx, q.dy, e.dx, e.dy);
    }
    curve(before[1], 0, before[2], 0, large, small);
    curve(m2, m1, m1, m2, small, large);
    curve(0, after[2], 0, after[1], 0, after[0]);
  }
  path.close();
  return path;
}

class SquircleBorder extends ShapeBorder {
  final double corner;
  const SquircleBorder(this.corner);
  @override
  EdgeInsetsGeometry get dimensions => EdgeInsets.zero;
  @override
  ShapeBorder scale(double t) => SquircleBorder(corner * t);
  @override
  Path getInnerPath(Rect rect, {TextDirection? textDirection}) => getOuterPath(rect, textDirection: textDirection);
  @override
  Path getOuterPath(Rect rect, {TextDirection? textDirection}) => buildSquirclePath(rect, corner);
  @override
  void paint(Canvas canvas, Rect rect, {TextDirection? textDirection}) {}
  @override
  bool operator ==(Object other) => other is SquircleBorder && other.corner == corner;
  @override
  int get hashCode => corner.hashCode;
}

/// A card painted with a continuous-corner squircle.
class SquircleCard extends StatelessWidget {
  const SquircleCard({
    super.key,
    required this.radius,
    required this.color,
    this.gradient,
    this.child,
    this.padding = EdgeInsets.zero,
    this.clipBehavior = Clip.antiAlias,
    this.onTap,
  });
  final double radius;
  final Color color;
  final Gradient? gradient;
  final Widget? child;
  final EdgeInsetsGeometry padding;
  final Clip clipBehavior;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final content = ClipPath(
      clipper: _SquircleClipper(radius),
      clipBehavior: clipBehavior,
      child: CustomPaint(
        painter: _SquirclePainter(radius, color, gradient),
        child: Padding(padding: padding, child: child),
      ),
    );
    if (onTap == null) return content;
    return GestureDetector(behavior: HitTestBehavior.opaque, onTap: onTap, child: content);
  }
}

class _SquircleClipper extends CustomClipper<Path> {
  final double radius;
  _SquircleClipper(this.radius);
  @override
  Path getClip(Size size) => buildSquirclePath(Offset.zero & size, radius);
  @override
  bool shouldReclip(_SquircleClipper oldClipper) => oldClipper.radius != radius;
}

class _SquirclePainter extends CustomPainter {
  final double radius;
  final Color color;
  final Gradient? gradient;
  _SquirclePainter(this.radius, this.color, [this.gradient]);
  @override
  void paint(Canvas canvas, Size size) {
    final path = buildSquirclePath(Offset.zero & size, radius);
    final paint = Paint();
    if (gradient != null) {
      paint.shader = gradient!.createShader(Offset.zero & size);
    } else {
      paint.color = color;
    }
    canvas.drawPath(path, paint);
  }
  @override
  bool shouldRepaint(_SquirclePainter oldDelegate) =>
      oldDelegate.radius != radius || oldDelegate.color != color || oldDelegate.gradient != gradient;
}
