import { ChangeDetectionStrategy, Component, ElementRef, OnDestroy, afterNextRender, input, output, signal, viewChild } from '@angular/core';
import { inject } from '@angular/core';
import { I18nService } from '../../../../core/services/i18n.service';
import { TranslatePipe } from '../../../../core/pipes/translate.pipe';
import { Modal } from '../../../../shared/modal/modal';

/* Minimal typing for the parts of Stripe.js that we use. */
interface StripeElement { mount(el: HTMLElement): void; destroy(): void; }
interface StripeElements { create(type: 'payment'): StripeElement; }
interface StripeJs {
  elements(opts: { clientSecret: string }): StripeElements;
  confirmPayment(opts: { elements: StripeElements; redirect: 'if_required' }): Promise<{ error?: { message?: string } }>;
}
type StripeFactory = (publishableKey: string) => StripeJs;

let loader: Promise<StripeFactory> | null = null;
function loadStripe(): Promise<StripeFactory> {
  const w = window as unknown as { Stripe?: StripeFactory };
  if (w.Stripe) { return Promise.resolve(w.Stripe); }
  loader ??= new Promise<StripeFactory>((resolve, reject) => {
    const s = document.createElement('script');
    s.src = 'https://js.stripe.com/v3/';
    s.async = true;
    s.onload = () => (w.Stripe ? resolve(w.Stripe) : reject(new Error('Stripe.js not available')));
    s.onerror = () => { loader = null; reject(new Error('Could not load Stripe.js')); };
    document.head.appendChild(s);
  });
  return loader;
}

/** Card form of Stripe (Payment Element). Used when the payment service runs with the real Stripe gateway. */
@Component({
  selector: 'app-stripe-card',
  imports: [Modal, TranslatePipe],
  templateUrl: './stripe-card.html',
  styleUrl: './stripe-card.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StripeCard implements OnDestroy {
  readonly publishableKey = input.required<string>();
  readonly clientSecret = input.required<string>();
  readonly paid = output<void>();
  readonly closed = output<void>();

  private readonly i18n = inject(I18nService);
  private readonly host = viewChild.required<ElementRef<HTMLElement>>('host');

  protected readonly ready = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  private stripe: StripeJs | null = null;
  private elements: StripeElements | null = null;
  private element: StripeElement | null = null;

  constructor() {
    afterNextRender(() => {
      loadStripe().then((factory) => {
        this.stripe = factory(this.publishableKey());
        this.elements = this.stripe.elements({ clientSecret: this.clientSecret() });
        this.element = this.elements.create('payment');
        this.element.mount(this.host().nativeElement);
        this.ready.set(true);
      }).catch((e: unknown) => this.error.set(e instanceof Error ? e.message : this.i18n.t('error.unknown')));
    });
  }

  ngOnDestroy(): void { this.element?.destroy(); }

  protected async pay(): Promise<void> {
    if (!this.stripe || !this.elements) { return; }
    this.busy.set(true);
    this.error.set('');
    const result = await this.stripe.confirmPayment({ elements: this.elements, redirect: 'if_required' });
    this.busy.set(false);
    if (result.error) { this.error.set(result.error.message ?? this.i18n.t('error.unknown')); }
    else { this.paid.emit(); }
  }
}
