import { Directive, EmbeddedViewRef, TemplateRef, ViewContainerRef, effect, inject, input } from '@angular/core';
import { AuthService } from '../../core/services/auth.service';

/** <button *appCan="'PRODUCT_CREATE'"> or *appCan="['A','B']" (any of them). Hides what the user may not use. */
@Directive({ selector: '[appCan]' })
export class Can {
  readonly appCan = input.required<string | string[]>();
  private readonly auth = inject(AuthService);
  private readonly tpl = inject(TemplateRef<unknown>);
  private readonly vcr = inject(ViewContainerRef);
  private view: EmbeddedViewRef<unknown> | null = null;

  constructor() {
    effect(() => {
      const needed = this.appCan();
      this.auth.user(); // re-check when the session changes
      const ok = this.auth.hasAny(...(Array.isArray(needed) ? needed : [needed]));
      if (ok && !this.view) { this.view = this.vcr.createEmbeddedView(this.tpl); }
      if (!ok && this.view) { this.vcr.clear(); this.view = null; }
    });
  }
}
