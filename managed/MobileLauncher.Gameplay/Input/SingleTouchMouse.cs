using System.Collections.Generic;
using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Input.Touch;

namespace MobileJoystick;

internal sealed class SingleTouchMouse
{
    private readonly LinkedList<(Vector2 Position, bool Pressed)> edges = new();
    private int? finger;
    private Vector2 latestPosition, pointer;
    private bool pressed, capturedControl, hasSampledTouch;
    private int? menuMode;
    private object menuState;

    internal void SetMenuPage(int? mode, object state)
    {
        if (mode == menuMode && ReferenceEquals(state, menuState)) return;
        // A queued tap or a held finger belongs to the page on which it began.
        hasSampledTouch |= edges.Count != 0 || finger.HasValue;
        edges.Clear();
        finger = null;
        pressed = capturedControl = false;
        menuMode = mode;
        menuState = state;
    }

    internal void Record(int id, TouchLocationState state, Vector2 position, bool reserved, bool captureReserved = false)
    {
        if (state == TouchLocationState.Pressed) {
            if (finger.HasValue || reserved && !captureReserved) return;
            // Discard a stale backlog after a long stall instead of replaying it into a new UI.
            if (edges.Count >= 64) {
                Reset();
                return;
            }
            finger = id;
            capturedControl = reserved;
            latestPosition = reserved ? edges.Last?.Value.Position ?? pointer : position;
            edges.AddLast((latestPosition, !reserved));
        }
        else if (id == finger) {
            if (!capturedControl) latestPosition = position;
            if (state is TouchLocationState.Released or TouchLocationState.Invalid) {
                if (state == TouchLocationState.Released || capturedControl)
                    edges.AddLast((latestPosition, false));
                else if (edges.Last is { Value.Pressed: true })
                    edges.RemoveLast();
                else
                    edges.AddLast((new Vector2(-1, -1), false));
                finger = null;
                capturedControl = false;
            }
        }
    }

    internal (Vector2 Position, bool Pressed)? Sample(bool retainIdlePointer)
    {
        // Terraria compares consecutive mouse states. Keep both edges even for a
        // tap that starts and finishes between two PlayerInput updates, then yield
        // once idle so external gamepad navigation is not overwritten.
        if (edges.First is { } edge) {
            (pointer, pressed) = edge.Value;
            hasSampledTouch = true;
            edges.RemoveFirst();
            return (pointer, pressed);
        }
        if (finger.HasValue) {
            pointer = latestPosition;
            return (pointer, pressed);
        }
        // In a touch-owned menu, keep publishing the release. Polling the same
        // finger through the native mouse after this point can recreate its DOWN.
        return (retainIdlePointer && hasSampledTouch) || pressed ? (pointer, pressed) : null;
    }

    internal void Reset(Vector2 position = default)
    {
        edges.Clear();
        finger = null;
        pointer = position;
        pressed = capturedControl = hasSampledTouch = false;
    }
}
