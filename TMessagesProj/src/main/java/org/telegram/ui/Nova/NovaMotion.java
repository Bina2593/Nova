/*
 * Nova: spring motion helpers.
 * Part of Nova, a fork of Telegram for Android, licensed under GNU GPL v. 2 or later.
 */

package org.telegram.ui.Nova;

import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import org.telegram.messenger.AndroidUtilities;

/** Spring physics for Nova: presses, staggered entrances. */
public final class NovaMotion {

    /**
     * A press driven by a real spring: it sinks quickly and comes back with a soft overshoot.
     * {@link #getProgress()} goes 0..1 (can overshoot a little below 0 on release).
     */
    public static final class Press {
        private final View view;
        private final FloatValueHolder holder = new FloatValueHolder(0f);
        private final SpringAnimation spring;
        private boolean pressed;
        public float touchX, touchY;

        public Press(View view) {
            this.view = view;
            spring = new SpringAnimation(holder);
            spring.setSpring(new SpringForce(0f));
            spring.setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE);
            spring.addUpdateListener((animation, value, velocity) -> view.invalidate());
        }

        public void setTouch(float x, float y) {
            touchX = x;
            touchY = y;
        }

        public void setPressed(boolean pressed) {
            if (this.pressed == pressed) {
                return;
            }
            this.pressed = pressed;
            final SpringForce force = spring.getSpring();
            if (pressed) {
                force.setStiffness(1400f);
                force.setDampingRatio(1f);
            } else {
                force.setStiffness(380f);
                force.setDampingRatio(0.42f);
            }
            force.setFinalPosition(pressed ? 1f : 0f);
            spring.start();
        }

        public float getProgress() {
            return holder.getValue();
        }

        /** The scale for this press: 1 at rest, {@code 1 - amount} fully pressed. */
        public float getScale(float amount) {
            return 1f - amount * holder.getValue();
        }

        public boolean isActive() {
            return pressed || spring.isRunning() || Math.abs(holder.getValue()) > 0.002f;
        }
    }

    /** Lets the children of a list come in one after another, each on a spring, the first time it draws them. */
    public static void staggerIn(ViewGroup list) {
        if (list == null) {
            return;
        }
        final ViewTreeObserver.OnPreDrawListener[] ref = new ViewTreeObserver.OnPreDrawListener[1];
        ref[0] = () -> {
            final int n = list.getChildCount();
            if (n == 0) {
                return true;
            }
            if (list.getViewTreeObserver().isAlive()) {
                list.getViewTreeObserver().removeOnPreDrawListener(ref[0]);
            }
            final float dy = AndroidUtilities.dp(38);
            for (int i = 0; i < n; i++) {
                final View child = list.getChildAt(i);
                child.setTranslationY(dy + i * AndroidUtilities.dp(6));
                child.setAlpha(0f);
                final long delay = Math.min(i, 12) * 28L;
                child.postOnAnimationDelayed(() -> {
                    final SpringAnimation ty = new SpringAnimation(child, DynamicAnimation.TRANSLATION_Y, 0f);
                    ty.getSpring().setStiffness(420f).setDampingRatio(0.72f);
                    ty.start();
                    child.animate().alpha(1f).setDuration(260).start();
                }, delay);
            }
            return true;
        };
        list.getViewTreeObserver().addOnPreDrawListener(ref[0]);
    }

    /** A one-off spring of a view property to a value. */
    public static SpringAnimation spring(View v, DynamicAnimation.ViewProperty property, float to, float stiffness, float damping) {
        final SpringAnimation a = new SpringAnimation(v, property, to);
        a.getSpring().setStiffness(stiffness).setDampingRatio(damping);
        a.start();
        return a;
    }

    private NovaMotion() {
    }
}
