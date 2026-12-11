using Microsoft.Xna.Framework;
using Microsoft.Xna.Framework.Input.Touch;
using Terraria;

namespace MobileJoystick;

internal static partial class MobileJoystickInput
{
	private static readonly MobileGrappleControl Grapple = new();
	private static int grappleContactThisFrame = int.MinValue;
	private static Vector2? pendingGrappleDirection;
	private static bool pendingTapAim;
	private static Vector2 lastStickAimDirection;
	private static Vector2 TapGrappleAim(Player player)
	{
		Vector2? cursor = MobilePrecisionMagnifier.DrawnLockCursor ?? (HasTouchAimPosition ? TouchCrosshairPosition : DrawnCursor);
		if (cursor == null && MobileTrackpad.Enabled) cursor = MobileTrackpad.ScreenPosition;
		if (cursor.HasValue) {
			Vector2 aim = cursor.Value - MobileWorldInteraction.ToScreen(player.Center);
			if (aim.LengthSquared() >= 1f) return Vector2.Normalize(aim);
		}
		// Smart aim hides its marker on release. A subsequent tap can still use its last direction.
		if (lastStickAimDirection != Vector2.Zero) return lastStickAimDirection;
		if (JoystickVector != Vector2.Zero) return Vector2.Normalize(JoystickVector);
		Vector2 velocity = new(player.velocity.X, player.velocity.Y * player.gravDir);
		if (velocity.LengthSquared() > .01f) return Vector2.Normalize(velocity);
		return player.direction < 0 ? -Vector2.UnitX : Vector2.UnitX;
	}
	internal static MobileGrappleControl ActiveGrapple => Grapple;
	internal static bool GrappleOwnsCursor => Grapple.Dragging && !AimStickHeld;
	internal static Vector2 GrappleCursor => ClampCursor(MobileWorldInteraction.ToScreen(Main.LocalPlayer.Center)
		+ Grapple.KnobOffset * (2f * Grapple.Button.Radius));
	private static bool IsGrappleContact(int id) => (Grapple.Active && Grapple.ContactId == id) || grappleContactThisFrame == id;

	private static void UpdateGrappleControl()
	{
		pendingGrappleDirection = null;
		grappleContactThisFrame = int.MinValue;
		if (Grapple.Active) {
			MobileControlButton? currentButton = null;
			foreach (MobileControlButton button in Layout.Buttons)
				if (button.Action == MobileControlAction.Grapple && button.Id == Grapple.Button.Id && button.Center == Grapple.Button.Center
					&& button.Radius == Grapple.Button.Radius) { currentButton = button; break; }
			if (!currentButton.HasValue) Grapple.Reset();
		}
		if (Grapple.Active) {
			bool found = false;
			foreach (MobileTouchContact contact in Contacts) {
				if (contact.Id != Grapple.ContactId) continue;
				found = true;
				grappleContactThisFrame = contact.Id;
				if (!IsButtonAvailable(Grapple.Button) || MouseItemBlocksWorld) { Grapple.Reset(); break; }
				Vector2? direction = Grapple.Update(contact, out bool tap);
				if (direction.HasValue) {
					pendingTapAim = tap;
					pendingGrappleDirection = direction;
					CurrentActions.Add(MobileControlAction.Grapple);
				}
				break;
			}
			if (!found) Grapple.Reset();
		}
		if (!Grapple.Active) {
			foreach (MobileTouchContact contact in Contacts) {
				if (contact.State != TouchLocationState.Pressed || IsGrappleContact(contact.Id) || IsRadialContact(contact.Id)
					|| contact.Id == joystickFingerId || contact.Id == attackFingerId || MouseItemBlocksWorld
					|| PanelBlocksHudContact(contact)) continue;
				foreach (MobileControlButton button in Layout.Buttons) {
					if (button.Action != MobileControlAction.Grapple || !IsButtonAvailable(button)
						|| !IsCapturedButton(contact.Id, button) || !button.Contains(contact.Position)) continue;
					Grapple.Begin(button, contact);
					grappleContactThisFrame = contact.Id;
					break;
				}
				if (Grapple.Active) break;
			}
		}
		if (Grapple.Active || grappleContactThisFrame != int.MinValue) HasAnyControlTouch = true;
	}

	internal static void AimNativeGrapple(On_Player.orig_QuickGrapple orig, Player player)
	{
		if (player.whoAmI != Main.myPlayer || !EnabledThisFrame || !pendingGrappleDirection.HasValue) {
			orig(player);
			return;
		}
		// The aim stick has now processed the release frame's input as well.
		Vector2 direction = pendingGrappleDirection.Value;
		if (pendingTapAim) direction = TapGrappleAim(player);
		pendingGrappleDirection = null;
		int oldX = Main.mouseX, oldY = Main.mouseY;
		try {
			// Native QuickGrapple handles gravity when reading the cursor. The
			// captured direction is already in display coordinates.
			Vector2 origin = Main.ReverseGravitySupport(player.Center - Main.screenPosition);
			Vector2 cursor = origin + direction * 440f;
			Main.mouseX = (int)cursor.X;
			Main.mouseY = (int)cursor.Y;
			orig(player);
		}
		finally { Main.mouseX = oldX; Main.mouseY = oldY; }
	}
}
