/// Whether this install shows the perks and how they unlock.
enum SupporterAvailability {
  /// No perk UI anywhere; a stored perk choice renders its default instead.
  hidden,

  /// Perks are usable without a purchase.
  free,

  /// Perks unlock through the Supporter in-app purchase.
  purchasable,
}
