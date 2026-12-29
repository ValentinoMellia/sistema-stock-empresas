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

/** The API sends no identifier: the name and the company are all there is to tell people apart. */
const samePerson = (one: SignedInUser, other: SignedInUser) =>
  one.name === other.name && one.company === other.company;

const sameUser = (one: SignedInUser | null, other: SignedInUser) =>
  !!one &&
  samePerson(one, other) &&
  one.role === other.role &&
  one.sellsToCompanies === other.sellsToCompanies &&
  one.twoFactor === other.twoFactor;

/** Who is using the web. The cookie belongs to the browser: this only remembers what the server said. */
@Injectable({ providedIn: 'root' })
export class Session {
  private readonly http = inject(HttpClient);
  private readonly current = signal<SignedInUser | null>(null);
  private readonly timedOut = signal(false);
  private readonly noAnswer = signal<HttpErrorResponse | null>(null);
  private readonly newcomer = signal<SignedInUser | null>(null);
  private asking = false;
  private known?: Promise<void>;
  private markKnown = () => {};

  readonly user = this.current.asReadonly();
  /** The server closed the session by itself, so the sign in screen has to explain it. */
  readonly expired = this.timedOut.asReadonly();
  /** Why the first question to the server failed: nobody knows yet if there is a session. */
  readonly unreachable = this.noAnswer.asReadonly();
  /** Somebody else signed in from another tab: what this one shows is not theirs. */
  readonly replacedBy = this.newcomer.asReadonly();

  /** Waits for the first answer of the server. If it fails it keeps waiting, until ask() works. */
  whenKnown(): Promise<void> {
    if (!this.known) {
      this.known = new Promise((resolve) => (this.markKnown = resolve));
      this.ask();
    }
    return this.known;
  }

  ask(): void {
    this.noAnswer.set(null);
    this.http.get<SignedInUser>(ADDRESS).subscribe({
      next: (user) => {
        this.current.set(user);
        this.markKnown();
      },
      error: (error: HttpErrorResponse) => {
        if (error.status === 401) {
          this.markKnown();
        } else {
          this.noAnswer.set(error);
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
      const now = this.current();
      if (before && now && samePerson(before, now) && !samePerson(now, user)) {
        this.newcomer.set(user);
        return false;
      }
      // Something changed meanwhile, so this answer is already old.
      if (now !== before) {
        return false;
      }
      // The same object while nothing changed: what is on its way still belongs to this person.
      if (!sameUser(before, user)) {
        this.current.set(user);
      }
      return true;
    } catch {
      // A session that ended is handled where all the others are.
      return false;
    }
  }

  /** The cookie is shared by all the tabs, so another one may have changed who is signed in. */
  async checkPerson(): Promise<void> {
    if (this.asking || !this.current() || this.newcomer()) {
      return;
    }
    this.asking = true;
    await this.refresh();
    this.asking = false;
  }

  private enter(user: SignedInUser): void {
    this.current.set(user);
    this.newcomer.set(null);
    this.timedOut.set(false);
  }

  async signOut(): Promise<void> {
    await firstValueFrom(this.http.delete(ADDRESS));
    this.current.set(null);
    this.timedOut.set(false);
  }

  expire(): void {
    this.current.set(null);
    this.timedOut.set(true);
  }
}
