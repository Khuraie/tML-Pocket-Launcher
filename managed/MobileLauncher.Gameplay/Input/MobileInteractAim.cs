using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Input.Touch;
using Terraria;
using Terraria.GameInput;

namespace MobileJoystick;

internal static partial class MobileJoystickInput
{
    private static int interactFingerId = int.MinValue, interactContactThisFrame = int.MinValue;
    private static MobileControlButton interactButton;
    internal static Vector2? DrawnCursor { get; set; }
    private static Vector2 interactStart, interactTapPosition;
    internal static bool InteractTapUsesCursor { get; private set; }
    private static bool interactDragging, interactCommitted, interactHoldInWorld, interactStartedInBag;
    private static int inventoryRepeatCountdown;
    internal static bool InventoryInteractRepeat { get; private set; }
    internal static bool InventoryInteractRepeated { get; set; }
    private const int InventoryHoldDelay = 20, InventoryRepeatDelay = 7;
    private static bool CanHoldInteractInWorld => CanUseWorldItem && !Main.playerInventory && Main.LocalPlayer.talkNPC < 0;
    internal static Vector2 InteractKnobOffset { get; private set; }
    internal static MobileControlButton InteractButton => interactButton;
    internal static bool InteractHeld => interactFingerId != int.MinValue;
    internal static bool InteractDragging => InteractHeld && interactDragging;
    internal static bool InteractDragCommitted => interactCommitted && interactDragging;
    internal static bool WorldInteractHeld => InteractHeld && interactHoldInWorld;
    internal static bool HasInteractAim => InteractDragging || interactCommitted || WorldInteractHeld;
    private static bool IsInteractContact(int id) => id == interactFingerId || id == interactContactThisFrame;

    private static void ResetInteractAim()
    {
        DrawnCursor = null;
        InteractTapUsesCursor = false;
        interactFingerId = interactContactThisFrame = int.MinValue;
        interactDragging = interactCommitted = interactHoldInWorld = interactStartedInBag = false;
        InventoryInteractRepeat = InventoryInteractRepeated = false;
        InteractKnobOffset = Vector2.Zero;
    }

    private static void UpdateInteractAim()
    {
        interactContactThisFrame = int.MinValue;
        interactCommitted = InventoryInteractRepeat = false;
        if (InteractHeld) {
            bool found = false;
            foreach (MobileTouchContact contact in Contacts) {
                if (contact.Id != interactFingerId) continue;
                found = true;
                interactContactThisFrame = contact.Id;
                if (contact.State == TouchLocationState.Invalid || !IsButtonAvailable(interactButton) || (!Main.mouseItem.IsAir && !MobileInventorySystem.Active)
                    || interactHoldInWorld && !CanHoldInteractInWorld || interactStartedInBag && !MobileInventorySystem.Active) {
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
                    if (!interactHoldInWorld && !InventoryInteractRepeated) {
                        interactCommitted = true;
                        CurrentActions.Add(MobileControlAction.Interact);
                    }
                }
                else if (interactStartedInBag && !interactDragging && --inventoryRepeatCountdown == 0) {
                    InventoryInteractRepeat = true;
                    inventoryRepeatCountdown = InventoryRepeatDelay;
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
                    // Choose once so opening a panel cannot turn this hold into a release click.
                    interactHoldInWorld = CanHoldInteractInWorld;
                    interactStartedInBag = MobileInventorySystem.Active;
                    InventoryInteractRepeated = false;
                    inventoryRepeatCountdown = InventoryHoldDelay;
                    // The HUD finger can hide or move the native cursor before its release.
                    InteractTapUsesCursor = DrawnCursor.HasValue;
                    interactTapPosition = DrawnCursor ?? SelectedInteractPosition();
                    interactDragging = false;
                    InteractKnobOffset = Vector2.Zero;
                    break;
                }
                if (InteractHeld) break;
            }
        }
        if (WorldInteractHeld) CurrentActions.Add(PlaceButtonUsesLeft ? MobileControlAction.UseItem : MobileControlAction.Interact);
        if (interactContactThisFrame != int.MinValue) HasAnyControlTouch = true;
    }

    internal static Vector2 InteractAimPosition => interactDragging
        ? ClampCursor(MobileWorldInteraction.ToScreen(Main.LocalPlayer.MountedCenter) + InteractKnobOffset * CharacterAimRadius)
        : WorldInteractHeld && AimOnlyWorld ? AimOnlyCursor : interactTapPosition;

    private static Vector2 SelectedInteractPosition()
    {
        if (!Main.playerInventory) {
            Vector2? target = MobileInteractionTarget.NativeTapTarget();
            if (target.HasValue) return MobileWorldInteraction.ToScreen(target.Value);
            if (Main.SmartCursorShowing && WorldGen.InWorld(Main.SmartCursorX, Main.SmartCursorY))
                return MobileWorldInteraction.ToScreen(new Point(Main.SmartCursorX, Main.SmartCursorY).ToWorldCoordinates());
            if (LockOnHelper.Enabled && LockOnHelper.AimedTarget is { active: true } npc)
                return MobileWorldInteraction.ToScreen(npc.Center);
        }
        return new Vector2(PlayerInput.RealScreenWidth, PlayerInput.RealScreenHeight) * .5f;
    }

    internal static float CharacterAimRadius => 80f * MobileJoystickLayout.GetControlScale(
        MobileJoystickConfig.Instance, PlayerInput.RealScreenWidth, PlayerInput.RealScreenHeight);
}
