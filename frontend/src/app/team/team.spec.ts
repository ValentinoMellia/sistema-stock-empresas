import { Component } from '@angular/core';
import { openScreen, pageOf, paramsOf } from '../../testing/screen';
import { Team } from './team';

@Component({ template: 'Inicio' })
class Home {}

const ROUTES = [
  { path: 'team', component: Team },
  { path: 'home', component: Home },
];
const PEPE = { id: 1, name: 'Pepe García', email: 'pepe@a.example', role: 'ADMIN', active: true };
const MARTA = {
  id: 2,
  name: 'Marta Ruiz',
  email: 'marta@a.example',
  role: 'OPERATOR',
  active: true,
};
const JUAN = { email: 'juan@a.example', role: 'SUPERVISOR', expiresAt: '2099-01-10T12:00:00Z' };
const ACCEPTED = { status: 202, statusText: 'Accepted' };
const LAST_ADMIN = [{ code: 'LAST_ADMIN' }, { status: 409, statusText: 'Conflict' }] as const;
const NOT_ALLOWED = [{ code: 'NOT_ALLOWED' }, { status: 403, statusText: 'Forbidden' }] as const;
const BUSY = [{ code: 'BUSY' }, { status: 503, statusText: 'Unavailable' }] as const;
const ME = {
  name: 'Ana Pérez',
  role: 'ADMIN',
  company: 'Distribuidora Norte',
  sellsToCompanies: false,
};

async function openTeam(
  people: object[] = [PEPE, MARTA],
  invitations: object[] = [JUAN],
  sells = true,
) {
  const screen = await openScreen(ROUTES, '/team', { role: 'ADMIN', sells });
  const answerInvitations = async () => {
    const again = { email: 'nuevo@a.example', role: 'SUPERVISOR', expiresAt: JUAN.expiresAt };
    (await screen.asked('/api/v1/invitations')).flush(pageOf([JUAN, again]));
    await screen.stable();
  };
  const answer = async (newPeople = people, newInvitations = invitations) => {
    (await screen.asked('/api/v1/users')).flush(pageOf(newPeople));
    (await screen.asked('/api/v1/invitations')).flush(pageOf(newInvitations));
    await screen.stable();
  };
  await answer();
  const choose = (label: string) => {
    const found = [...screen.element().querySelectorAll('dialog label')].find((l) =>
      l.textContent!.trim().startsWith(label),
    )!;
    found.querySelector('input')!.click();
  };
  return { ...screen, answer, answerInvitations, choose };
}

describe('Team', () => {
  it('shows who works here, and who was invited', async () => {
    const { text, has } = await openTeam([PEPE, { ...MARTA, active: false }]);

    ['Pepe García', 'Administrador', 'Activo', 'Desactivado', 'juan@a.example'].forEach((part) =>
      expect(text()).toContain(part),
    );
    expect(has('Cambiar rol o desactivar a Pepe García')).toBe(true);
    // The contract has no way to bring them back.
    expect(has('Cambiar rol o desactivar a Marta Ruiz')).toBe(false);
  });

  it.each([
    [true, ['Empleados']],
    [false, []],
  ])('shows the side of the network only if it sells: %s', async (sells, current) => {
    const { element } = await openTeam([PEPE], [], sells);

    const tabs = [...element().querySelectorAll('app-tabs a')];
    expect(tabs.map((a) => a.textContent)).toEqual(sells ? ['Empleados', 'Mi red'] : []);
    const marked = tabs.filter((a) => a.getAttribute('aria-current') === 'page');
    expect(marked.map((a) => a.textContent)).toEqual(current);
  });

  it('says which invitation expired, and keeps when it did', async () => {
    const old = { email: 'viejo@a.example', role: 'OPERATOR', expiresAt: '2020-01-10T12:00:00Z' };
    const { element } = await openTeam([PEPE], [JUAN, old]);

    const expiry = [...element().querySelectorAll('td[data-label=Vence]')].map((td) =>
      td.textContent!.trim(),
    );
    expect(expiry[0]).not.toContain('Vencida');
    expect(expiry[1]).toContain('Vencida');
    expect(expiry[1]).toContain('10/1/2020');
  });

  it('warns that whoever is deactivated cannot come back', async () => {
    const { press, dialog } = await openTeam();
    press('Cambiar rol o desactivar a Marta Ruiz');
    press('Desactivar a Marta Ruiz');

    await vi.waitFor(() =>
      expect(dialog()!.textContent).toContain(
        'No se puede reactivar, y su mail no se puede usar en otra cuenta.',
      ),
    );
  });

  it('asks for the page of each list by itself', async () => {
    const { router, asked, server } = await openTeam();
    router.navigateByUrl('/team?page=2');

    expect(paramsOf(await asked('/api/v1/users'))).toEqual({ page: '1' });
    server.expectNone('/api/v1/invitations');

    router.navigateByUrl('/team?page=2&invitations=3');
    expect(paramsOf(await asked('/api/v1/invitations'))).toEqual({ page: '2' });
  });

  it('invites with a mail and a role', async () => {
    const { press, write, choose, asked, answerInvitations, dialog, text } = await openTeam();
    press('Invitar empleado');
    write('Mail', 'nuevo@a.example');
    choose('Supervisor');
    press('Mandar invitación');
    const request = await asked('/api/v1/invitations', 'POST');
    expect(request.request.body).toEqual({ email: 'nuevo@a.example', role: 'SUPERVISOR' });
    request.flush(null, ACCEPTED);
    await answerInvitations();

    expect(dialog()).toBeNull();
    expect(text()).toContain('nuevo@a.example');
  });

  it('does not invite without a mail nor a role', async () => {
    const { press, write, text, server } = await openTeam();
    press('Invitar empleado');
    write('Mail', 'nuevo');
    press('Mandar invitación');

    expect(text()).toContain('Tiene que ser como nombre@empresa.com.');
    expect(text()).toContain('Elegí un rol.');
    server.expectNone({ method: 'POST', url: '/api/v1/invitations' });
  });

  it('keeps what was written when the mail could not be sent', async () => {
    const { press, write, choose, asked, box, text } = await openTeam();
    press('Invitar empleado');
    write('Mail', 'nuevo@a.example');
    choose('Operador');
    press('Mandar invitación');
    (await asked('/api/v1/invitations', 'POST')).flush(
      { code: 'MAIL_UNAVAILABLE' },
      { status: 503, statusText: 'Unavailable' },
    );

    await vi.waitFor(() => expect(text()).toContain('No pudimos mandar el mail.'));
    expect(box('Mail').value).toBe('nuevo@a.example');
  });

  it('sends the link again with the same role, and only once', async () => {
    const { press, asked, answerInvitations, text } = await openTeam();
    press('Invitar de nuevo a juan@a.example');
    press('Invitar de nuevo a juan@a.example');
    const request = await asked('/api/v1/invitations', 'POST');
    expect(request.request.body).toEqual({ email: 'juan@a.example', role: 'SUPERVISOR' });
    request.flush(null, ACCEPTED);
    await answerInvitations();

    expect(text()).toContain('vence en 48 horas');
  });

  it('reads the invitations again when the link may have been sent', async () => {
    const { press, asked, answerInvitations, text } = await openTeam();
    press('Invitar de nuevo a juan@a.example');
    (await asked('/api/v1/invitations', 'POST')).flush(
      { code: 'MAIL_UNAVAILABLE' },
      { status: 503, statusText: 'Unavailable' },
    );
    await answerInvitations();

    expect(text()).toContain('No pudimos mandar el mail.');
    expect(text()).toContain('nuevo@a.example');
  });

  it('takes to the home whoever is no longer an administrator, instead of trying for ever', async () => {
    const { router, press, asked, has } = await openTeam();
    router.navigateByUrl('/team?page=2');
    (await asked('/api/v1/users')).flush(
      { code: 'NOT_ALLOWED' },
      { status: 403, statusText: 'Forbidden' },
    );
    await vi.waitFor(() => expect(has('Probar de nuevo')).toBe(true));
    press('Probar de nuevo');
    (await asked('/api/v1/session')).flush({ ...ME, role: 'OPERATOR' });

    await vi.waitFor(() => expect(router.url).toBe('/home'));
  });

  it('changes the role', async () => {
    const { press, choose, asked, answer, text } = await openTeam();
    press('Cambiar rol o desactivar a Marta Ruiz');
    choose('Supervisor');
    press('Guardar rol');
    const request = await asked('/api/v1/users/2/role', 'PUT');
    expect(request.request.body).toEqual({ role: 'SUPERVISOR' });
    request.flush({ ...MARTA, role: 'SUPERVISOR' });
    (await asked('/api/v1/session')).flush(ME);
    await answer([PEPE, { ...MARTA, role: 'SUPERVISOR' }]);

    expect(text()).toContain('Marta Ruiz ahora es supervisor.');
  });

  it('explains that somebody has to be the administrator', async () => {
    const { press, choose, asked, dialog, text } = await openTeam();
    press('Cambiar rol o desactivar a Pepe García');
    choose('Operador');
    press('Guardar rol');
    (await asked('/api/v1/users/1/role', 'PUT')).flush(...LAST_ADMIN);

    await vi.waitFor(() => expect(text()).toContain('Tiene que quedar al menos un administrador.'));
    expect(dialog()).not.toBeNull();
  });

  it('deactivates, after asking', async () => {
    const { press, asked, answer, text, server, stable } = await openTeam();
    press('Cambiar rol o desactivar a Marta Ruiz');
    press('Desactivar a Marta Ruiz');
    await stable();
    expect(text()).toContain('¿Desactivar a Marta Ruiz?');
    server.expectNone('/api/v1/users/2/deactivate');
    press('Desactivar');
    (await asked('/api/v1/users/2/deactivate', 'POST')).flush(null);
    (await asked('/api/v1/session')).flush(ME);
    await answer([PEPE, { ...MARTA, active: false }]);

    expect(text()).toContain('Marta Ruiz ya no puede entrar.');
  });

  it('explains that the last administrator cannot be deactivated', async () => {
    const { press, asked, text, stable } = await openTeam();
    press('Cambiar rol o desactivar a Pepe García');
    press('Desactivar a Pepe García');
    await stable();
    press('Desactivar');
    (await asked('/api/v1/users/1/deactivate', 'POST')).flush(...LAST_ADMIN);

    await vi.waitFor(() => expect(text()).toContain('Tiene que quedar al menos un administrador.'));
  });

  it('takes to the home whoever stops being an administrator', async () => {
    const { press, choose, asked, router } = await openTeam();
    press('Cambiar rol o desactivar a Pepe García');
    choose('Operador');
    press('Guardar rol');
    (await asked('/api/v1/users/1/role', 'PUT')).flush({ ...PEPE, role: 'OPERATOR' });
    (await asked('/api/v1/session')).flush({ ...ME, role: 'OPERATOR' });

    await vi.waitFor(() => expect(router.url).toBe('/home'));
  });

  it('reads the list again when nobody knows if it was done', async () => {
    const { press, asked, answer, text, stable } = await openTeam();
    press('Cambiar rol o desactivar a Marta Ruiz');
    press('Desactivar a Marta Ruiz');
    await stable();
    press('Desactivar');
    (await asked('/api/v1/users/2/deactivate', 'POST')).error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(text()).toContain('No pudimos completar la operación.'));
    press('Volver');
    (await asked('/api/v1/session')).flush(ME);
    await answer([PEPE, { ...MARTA, active: false }]);

    expect(text()).toContain('Desactivado');
  });

  it('says that nothing was saved when the first try to deactivate finds it busy', async () => {
    const { press, asked, text, stable } = await openTeam();
    press('Cambiar rol o desactivar a Marta Ruiz');
    press('Desactivar a Marta Ruiz');
    await stable();
    press('Desactivar');
    (await asked('/api/v1/users/2/deactivate', 'POST')).flush(...BUSY);

    await vi.waitFor(() => expect(text()).toContain('no se guardó nada'));
  });

  it('says it too on the first try to change the role', async () => {
    const { press, choose, asked, text } = await openTeam();
    press('Cambiar rol o desactivar a Marta Ruiz');
    choose('Supervisor');
    press('Guardar rol');
    (await asked('/api/v1/users/2/role', 'PUT')).flush(...BUSY);

    await vi.waitFor(() => expect(text()).toContain('no se guardó nada'));
  });

  it('does not promise that nothing was saved when busy follows a lost answer', async () => {
    const { press, asked, text, stable } = await openTeam();
    press('Cambiar rol o desactivar a Marta Ruiz');
    press('Desactivar a Marta Ruiz');
    await stable();
    press('Desactivar');
    (await asked('/api/v1/users/2/deactivate', 'POST')).error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(text()).toContain('No pudimos completar la operación.'));
    press('Desactivar');
    (await asked('/api/v1/users/2/deactivate', 'POST')).flush(...BUSY);

    await vi.waitFor(() => expect(text()).toContain('No pudimos completar la operación.'));
    expect(text()).not.toContain('no se guardó nada');
  });

  it('does not promise it either when changing the role', async () => {
    const { press, choose, asked, text, stable } = await openTeam();
    press('Cambiar rol o desactivar a Marta Ruiz');
    choose('Supervisor');
    press('Guardar rol');
    (await asked('/api/v1/users/2/role', 'PUT')).error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(text()).toContain('No pudimos completar la operación.'));
    press('Guardar rol');
    (await asked('/api/v1/users/2/role', 'PUT')).flush(...BUSY);

    await vi.waitFor(() => expect(text()).toContain('No pudimos completar la operación.'));
    expect(text()).not.toContain('no se guardó nada');
  });

  it('reads the session and the list again when something is no longer allowed', async () => {
    const { press, asked, answer, text, stable } = await openTeam();
    press('Cambiar rol o desactivar a Marta Ruiz');
    press('Desactivar a Marta Ruiz');
    await stable();
    press('Desactivar');
    (await asked('/api/v1/users/2/deactivate', 'POST')).flush(...NOT_ALLOWED);
    await vi.waitFor(() => expect(text()).toContain('No tenés permiso para hacer esto.'));
    press('Volver');
    (await asked('/api/v1/session')).flush(ME);
    await answer([PEPE, { ...MARTA, active: false }]);

    expect(text()).toContain('Desactivado');
  });

  it('still reads again after trying once more what was not allowed', async () => {
    const { press, asked, answer, text, stable } = await openTeam();
    press('Cambiar rol o desactivar a Marta Ruiz');
    press('Desactivar a Marta Ruiz');
    await stable();
    press('Desactivar');
    (await asked('/api/v1/users/2/deactivate', 'POST')).flush(...NOT_ALLOWED);
    await vi.waitFor(() => expect(text()).toContain('No tenés permiso para hacer esto.'));
    press('Desactivar');
    (await asked('/api/v1/users/2/deactivate', 'POST')).flush(
      { code: 'TOO_MANY_REQUESTS' },
      { status: 429, statusText: 'Too Many Requests' },
    );
    await vi.waitFor(() => expect(text()).toContain('Esperá un momento'));
    press('Volver');
    (await asked('/api/v1/session')).flush(ME);
    await answer([PEPE, { ...MARTA, active: false }]);

    expect(text()).toContain('Desactivado');
  });

  it('takes to the home whoever may no longer send an invitation again', async () => {
    const { press, asked, router } = await openTeam();
    press('Invitar de nuevo a juan@a.example');
    (await asked('/api/v1/invitations', 'POST')).flush(...NOT_ALLOWED);
    (await asked('/api/v1/session')).flush({ ...ME, role: 'OPERATOR' });

    await vi.waitFor(() => expect(router.url).toBe('/home'));
  });

  it('puts the focus on the role the person has', async () => {
    const { press, dialog } = await openTeam();
    press('Cambiar rol o desactivar a Pepe García');

    // showModal of the browser focuses what says autofocus; jsdom has none.
    const focused = [...dialog()!.querySelectorAll<HTMLInputElement>('[autofocus]')];
    expect(focused.map((input) => input.value)).toEqual(['ADMIN']);
  });

  it.each([
    ['page', 0, '/team?invitations=1'],
    ['invitations', 1, '/team?page=1'],
  ])('offers the way back from a %s that is not there', async (param, list, back) => {
    const { router, press, asked, text, element, stable } = await openTeam();
    const other = param === 'page' ? 'invitations' : 'page';
    router.navigateByUrl(`/team?${other}=1&${param}=9`);
    (await asked(list ? '/api/v1/invitations' : '/api/v1/users')).flush({
      content: [],
      page: { number: 8, size: 20, totalElements: 28, totalPages: 2 },
    });
    await stable();
    const pager = () => element().querySelectorAll('app-pager')[list];
    expect(pager().textContent).toContain('No queda nada en esta página');
    expect(text()).not.toContain('a 28 de 28');
    expect(text()).not.toContain('Página 9 de 2');

    press('Ver la primera página');
    await vi.waitFor(() => expect(router.url).toBe(back));
    expect(pager().contains(document.activeElement)).toBe(true);
  });
});
