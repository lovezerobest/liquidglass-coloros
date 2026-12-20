package com.liquidglass.material;

import androidx.compose.ui.graphics.Shape;
import androidx.compose.ui.graphics.drawscope.DrawScope;
import com.kyant.backdrop.BackdropEffectScopeImpl;

/**
 * Supplies host drawing geometry to Backdrop's Android implementation.
 *
 * All color grading, blur and refraction now go through Backdrop's official
 * colorControls -> blur -> lens chain on an offscreen RenderNode; this class
 * only carries the rounded-rect shape.
 */
public final class AndroidBackdropScope extends BackdropEffectScopeImpl {
    private final Shape shape;

    private AndroidBackdropScope(Shape shape) {
        this.shape = shape;
    }

    public static AndroidBackdropScope create(Shape shape, DrawScope drawScope) {
        AndroidBackdropScope scope = new AndroidBackdropScope(shape);
        scope.update(drawScope);
        return scope;
    }

    @Override
    public Shape getShape() {
        return shape;
    }
}
