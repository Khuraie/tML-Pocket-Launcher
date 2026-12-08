using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Input.Touch;
using Terraria;
using Terraria.GameInput;

namespace MobileJoystick;

internal static partial class MobileJoystickInput
{
    private static int interactFingerId = int.MinValue, interactContactThisFrame = int.MinValue;
    private static MobileControlButton interactButton;
    private static Vector2 interactStart;
    private static bool interactDragging, interactCommitted;
    internal static Vector2 InteractKnobOffset { get; private set; }
    internal static MobileControlButton InteractButton => interactButton;
    internal static bool InteractHeld => interactFingerId != int.MinValue;
    internal static bool InteractDragging => InteractHeld && interactDragging;
    internal static bool InteractDragCommitted => interactCommitted && interactDragging;
    internal static bool HasInteractAim => InteractDragging || interactCommitted;
    private static bool IsInteractContact(int id) => id == interactFingerId || id == interactContactThisFrame;

    private static void ResetInteractAim()
    {
        interactFingerId = interactContactThisFrame = int.MinValue;
        interactDragging = interactCommitted = false;
        InteractKnobOffset = Vector2.Zero;
    }

    private static void UpdateInteractAim()
    {
        interactContactThisFrame = int.MinValue;
        interactCommitted = false;
        if (InteractHeld) {
            bool found = false;
            foreach (MobileTouchContact contact in Contacts) {
                if (contact.Id != interactFingerId) continue;
                found = true;
                interactContactThisFrame = contact.Id;
                if (contact.State == TouchLocationState.Invalid || !IsButtonAvailable(interactButton) || (!Main.mouseItem.IsAir && !MobileInventorySystem.Active)) {
                    interactFingerId = int.MinValue;
                    break;
                }
                Vector2 delta = contact.Position - interactStart;
                float radius = System.Math.Max(1f, interactButton.Radius);
                float threshold = System.Math.Max(4f, radius * .2f);
                interactDragging |= delta.LengthSquared() >= threshold * threshold;
                if (interactDragging) {
                    InteractKnobOffset = delta / radius;
                    if (InteractKnobOffset.LengthSquared() > 1f) InteractKnobOffset = Vector2.Normalize(InteractKnobOffset);
                }
                if (contact.IsReleased) {
                    interactFingerId = int.MinValue;
                    interactCommitted = true;
                    CurrentActions.Add(MobileControlAction.Interact);
                }
                break;
            }
            if (!found) ResetInteractAim();
        }
        if (!InteractHeld && interactContactThisFrame == int.MinValue) {
            foreach (MobileTouchContact contact in Contacts) {
                if (contact.State != TouchLocationState.Pressed || IsGrappleContact(contact.Id) || IsRadialContact(contact.Id)
                    || contact.Id == joystickFingerId || contact.Id == attackFingerId || (!Main.mouseItem.IsAir && !MobileInventorySystem.Active)
                    || PanelBlocksHudContact(contact)) continue;
                foreach (MobileControlButton button in Layout.Buttons) {
                    if (button.Action != MobileControlAction.Interact || !IsButtonAvailable(button)
                        || !IsCapturedButton(contact.Id, button) || !button.Contains(contact.Position)) continue;
                    interactFingerId = interactContactThisFrame = contact.Id;
                    interactButton = button;
                    interactStart = contact.Position;
                    interactDragging = false;
                    InteractKnobOffset = Vector2.Zero;
                    break;
                }
                if (InteractHeld) break;
            }
        }
        if (interactContactThisFrame != int.MinValue) HasAnyControlTouch = true;
    }

    internal static Vector2 InteractAimPosition => interactDragging
        ? ClampCursor(MobileWorldInteraction.ToScreen(Main.LocalPlayer.MountedCenter) + InteractKnobOffset * CharacterAimRadius)
        : new Vector2(PlayerInput.RealScreenWidth * .5f, PlayerInput.RealScreenHeight * .5f);

    internal static float CharacterAimRadius => 80f * MobileJoystickLayout.GetControlScale(
        MobileJoystickConfig.Instance, PlayerInput.RealScreenWidth, PlayerInput.RealScreenHeight);
}
