import { ChangeDetectionStrategy, Component, computed, effect, input, signal } from '@angular/core';

/**
 * Product picture. Shows the image from the product's Image URL and, when there is none or it cannot be loaded,
 * a tinted tile with the product's initials, so a layout never breaks because of a bad link.
 * The size comes from the parent: the component fills the box it is placed in (set width and height on it).
 */
@Component({
  selector: 'app-product-thumb',
  templateUrl: './product-thumb.html',
  styleUrl: './product-thumb.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProductThumb {
  readonly url = input<string | null | undefined>(null);
  readonly name = input<string>('');
  /** contain keeps a whole packshot visible (default); cover fills the box. */
  readonly fit = input<'contain' | 'cover'>('contain');

  protected readonly failed = signal(false);
  protected readonly src = computed(() => (this.url() ?? '').trim());
  protected readonly initials = computed(() => {
    const words = this.name().trim().split(/\s+/).filter(Boolean);
    return ((words[0]?.[0] ?? '?') + (words.length > 1 ? words[1][0] : '')).toUpperCase();
  });
  protected readonly hue = computed(() => {
    let h = 0;
    for (const c of this.name()) { h = (h * 31 + c.charCodeAt(0)) % 360; }
    return h;
  });

  constructor() {
    // a new link gets a new chance
    effect(() => { this.src(); this.failed.set(false); });
  }

  protected onError(): void { this.failed.set(true); }
}
