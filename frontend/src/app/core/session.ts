import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

export type Role = 'PLATFORM_ADMIN' | 'ADMIN' | 'SUPERVISOR' | 'OPERATOR';

export interface SignedInUser {
  name: string;
  role: Role;
  /** Null only for the administrator of the platform. */
  company: string | null;
  sellsToCompanies: boolean;
  /** Also asks for a code to sign in. Without it, nobody knows. */
  twoFactor?: boolean;
}

const ADDRESS = '/api/v1/session';

/** Who is using the web. The cookie belongs to the browser: this only remembers what the server said. */
@Injectable({ providedIn: 'root' })
export class Session {
  private readonly http = inject(HttpClient);
  private readonly current = signal<SignedInUser | null>(null);
  private readonly timedOut = signal(false);
  private readonly noAnswer = signal(false);
  private known?: Promise<void>;
  private markKnown = () => {};

  readonly user = this.current.asReadonly();
  /** The server closed the session by itself, so the sign in screen has to explain it. */
  readonly expired = this.timedOut.asReadonly();
  /** The first question to the server failed: nobody knows yet if there is a session. */
  readonly unreachable = this.noAnswer.asReadonly();

  /** Waits for the first answer of the server. If it fails it keeps waiting, until ask() works. */
  whenKnown(): Promise<void> {
    if (!this.known) {
      this.known = new Promise((resolve) => (this.markKnown = resolve));
      this.ask();
    }
    return this.known;
  }

  ask(): void {
    this.noAnswer.set(false);
    this.http.get<SignedInUser>(ADDRESS).subscribe({
      next: (user) => {
        this.current.set(user);
        this.markKnown();
      },
      error: (error: HttpErrorResponse) => {
        if (error.status === 401) {
          this.markKnown();
        } else {
          this.noAnswer.set(true);
        }
      },
    });
  }

  /** Without a session yet when the account also asks for a code: enterCode() finishes it. */
  async signIn(email: string, password: string): Promise<'signed-in' | 'code-required'> {
    const answer = await firstValueFrom(
      this.http.post<SignedInUser | { codeRequired: true }>(ADDRESS, { email, password }),
    );
    if ('codeRequired' in answer && answer.codeRequired) {
      return 'code-required';
    }
    this.enter(answer as SignedInUser);
    return 'signed-in';
  }

  async enterCode(code: string): Promise<void> {
    this.enter(await firstValueFrom(this.http.post<SignedInUser>(`${ADDRESS}/code`, { code })));
  }

  /** What this person has just changed, already accepted by the server. */
  update(change: Partial<Pick<SignedInUser, 'sellsToCompanies' | 'twoFactor'>>): void {
    this.current.update((user) => user && { ...user, ...change });
  }

  /** Asks again who this is and what changed. False if nobody answered: nothing changes. */
  async refresh(): Promise<boolean> {
    const before = this.current();
    try {
      const user = await firstValueFrom(this.http.get<SignedInUser>(ADDRESS));
      // Something changed meanwhile, so this answer is already old.
      if (this.current() !== before) {
        return false;
      }
      this.current.set(user);
      return true;
    } catch {
      // A session that ended is handled where all the others are.
      return false;
    }
  }

  private enter(user: SignedInUser): void {
    this.current.set(user);
    this.timedOut.set(false);
  }

  async signOut(): Promise<void> {
    await firstValueFrom(this.http.delete(ADDRESS));
    this.current.set(null);
  }

  expire(): void {
    this.current.set(null);
    this.timedOut.set(true);
  }
}
