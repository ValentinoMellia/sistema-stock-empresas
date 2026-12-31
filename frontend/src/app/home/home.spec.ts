import { HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { openScreen, pageOf, paramsOf } from '../../testing/screen';
import { Home } from './home';

const ROUTES = [{ path: 'home', component: Home }];
const purchase = (id: number, otherCompany = 'Distribuidora Norte') => ({
  ...{ id, otherCompany, status: '', shipmentStatus: null, total: 34200 },
  createdAt: '2026-01-10T12:00:00Z',
});
const shipment = (id: number) => ({
  ...{ id, otherCompany: 'Kiosco Don Pepe', status: '', purchaseId: 128, total: 34200 },
  createdAt: '2026-01-10T12:00:00Z',
});

/** Opens the home and answers each list: with nothing, unless it is one of these. */
async function openHome(sells: boolean, lists: Record<string, object> = {}) {
  const screen = await openScreen(ROUTES, '/home', { sells });
  const asked: string[] = [];
  const answerAll = async () => {
    const requests = TestBed.inject(HttpTestingController).match(() => true);
    for (const request of requests) {
      const { side, status, ...order } = paramsOf(request);
      expect(order).toEqual({ sort: 'createdAt,asc' });
      const key = `${request.request.url.split('/').at(-1)} ${side} ${status}`;
      asked.push(key);
      const answer = lists[key];
      if (answer && 'fails' in answer) {
        request.flush(null, { status: answer.fails as number, statusText: 'Error' });
      } else {
        request.flush(lists[key] ?? pageOf([]));
      }
    }
    await screen.stable();
  };
  await answerAll();
  return { ...screen, asked, answerAll };
}

const EMPTY = 'Acá van a aparecer tus tareas pendientes';
const FOR_SELLERS = 'Por ejemplo, un pedido para responder o un envío para contar.';
const FOR_OTHERS = 'Por ejemplo, un envío para contar o un cambio para confirmar.';

const BUYING = [
  'shipments RECEIVED IN_TRANSIT',
  'purchases BOUGHT ADJUSTED',
  'purchases BOUGHT ON_HOLD',
  'purchases BOUGHT SENT',
];
/** Also for a company that stopped selling: it has to close what it had sent. */
const DIFFERENCES = 'shipments SENT WITH_DIFFERENCES';
const SELLING = ['purchases SOLD SENT', 'purchases SOLD ACCEPTED', DIFFERENCES];

describe('Home', () => {
  it('shows who buys what they have to do, and what others have to answer', async () => {
    const { asked, text, element } = await openHome(false, {
      [BUYING[0]]: pageOf([shipment(57)]),
      [BUYING[1]]: pageOf([purchase(127)]),
      [BUYING[2]]: pageOf([purchase(126)]),
      [BUYING[3]]: pageOf([purchase(128)]),
    });

    expect([...asked].sort()).toEqual([...BUYING, DIFFERENCES].sort());
    expect(element().querySelector('h1')?.textContent).toBe('Tenés 3 cosas para hacer');
    expect(text()).not.toContain(EMPTY);
    const links = [...element().querySelectorAll('td a')].map((a) => a.getAttribute('href'));
    expect(links).toEqual([
      ...['/shipments/57/count', '/purchases/127', '/purchases/126', '/purchases/128'],
    ]);
    ['Contar lo que llegó', 'Esperando a otra empresa', 'Pedido 128', '$ 34.200'].forEach((part) =>
      expect(text()).toContain(part),
    );
  });

  it('also shows who sells what others wait from them', async () => {
    const { asked, text, element, has } = await openHome(true, {
      [SELLING[0]]: pageOf([purchase(128, 'Kiosco Don Pepe')]),
      [SELLING[1]]: pageOf([purchase(125, 'Kiosco Don Pepe')]),
      [DIFFERENCES]: pageOf([shipment(54)]),
    });

    expect([...asked].sort()).toEqual([...BUYING, ...SELLING].sort());
    expect(element().querySelector('h1')?.textContent).toBe('Tenés 3 cosas para hacer');
    const links = [...element().querySelectorAll('td a')].map((a) => a.getAttribute('href'));
    expect(links).toEqual(['/purchases/128', '/purchases/125', '/shipments/54']);
    ['Responder un pedido', 'Despachar', 'Revisar una diferencia'].forEach((what) =>
      expect(text()).toContain(what),
    );
    expect(has('Envío sin pedido')).toBe(true);
  });

  it('shows the differences of what a company sent before it stopped selling', async () => {
    const { text } = await openHome(false, { [DIFFERENCES]: pageOf([shipment(54)]) });

    expect(text()).toContain('Tenés 1 cosa para hacer');
    expect(text()).toContain('Revisar una diferencia');
  });

  it('is called "Tareas" while it loads', async () => {
    const { element } = await openScreen(ROUTES, '/home', { sells: false });

    expect(element().querySelector('h1')?.textContent).toBe('Tareas');
    expect(element().textContent).not.toContain(EMPTY);
  });

  it('is called "Tareas" when a list failed', async () => {
    const { element, text } = await openHome(false, { [BUYING[1]]: { fails: 500 } });

    expect(element().querySelector('h1')?.textContent).toBe('Tareas');
    expect(text()).not.toContain(EMPTY);
  });

  it('does not count what another company has to do', async () => {
    const { element, text } = await openHome(false, { [BUYING[3]]: pageOf([purchase(128)]) });

    expect(element().querySelector('h1')?.textContent).toBe('No tenés nada pendiente');
    expect(text()).toContain('Esperando a otra empresa');
    expect(text().indexOf(EMPTY)).toBeGreaterThan(-1);
    expect(text().indexOf(EMPTY)).toBeLessThan(text().indexOf('Esperando a otra empresa'));
  });

  it('says that there is nothing to do', async () => {
    const { element, text, has } = await openHome(false);

    expect(element().querySelector('h1')?.textContent).toBe('No tenés nada pendiente');
    expect(text()).not.toContain('Esperando a otra empresa');
    expect(has('Hacer un pedido')).toBe(true);
    expect(has('Envío sin pedido')).toBe(false);
    expect(text()).toContain(EMPTY);
    expect(text()).toContain(FOR_OTHERS);
    expect(text()).not.toContain(FOR_SELLERS);
    const icon = element().querySelector('app-icon');
    expect(icon?.getAttribute('aria-hidden')).toBe('true');
  });

  it('counts all of them, and takes to the ones that do not fit', async () => {
    const many = { ...pageOf([purchase(127)]) };
    many.page = { ...many.page, totalElements: 25 };
    const { element } = await openHome(false, { [BUYING[1]]: many });

    expect(element().querySelector('h1')?.textContent).toBe('Tenés 25 cosas para hacer');
    const rest = [...element().querySelectorAll('a')].find((a) => a.textContent?.includes('25'));
    expect(rest?.getAttribute('href')).toBe('/purchases?side=bought&status=ADJUSTED');
  });

  it('never says that there is nothing when a list failed', async () => {
    const lists: Record<string, object> = { [BUYING[1]]: { fails: 500 } };
    const { text, press, answerAll } = await openHome(false, lists);
    expect(text()).not.toContain('No tenés nada pendiente');

    lists[BUYING[1]] = pageOf([purchase(127)]);
    press('Probar de nuevo');
    await answerAll();
    expect(text()).toContain('Tenés 1 cosa para hacer');
  });

  it('shows who sells both kinds of shipments, the ones it sent first', async () => {
    const { element } = await openHome(true, {
      [BUYING[0]]: pageOf([shipment(57)]),
      [DIFFERENCES]: pageOf([shipment(54)]),
    });

    expect(element().querySelector('h1')?.textContent).toBe('Tenés 2 cosas para hacer');
    const links = [...element().querySelectorAll('td a')].map((a) => a.getAttribute('href'));
    expect(links).toEqual(['/shipments/54', '/shipments/57/count']);
  });

  it('says to who sells that there is nothing to do', async () => {
    const { element, text } = await openHome(true);

    expect(element().querySelector('h1')?.textContent).toBe('No tenés nada pendiente');
    expect(text()).toContain(EMPTY);
    expect(text()).toContain(FOR_SELLERS);
    expect(text()).not.toContain(FOR_OTHERS);
  });

  it.each([500, 429, 404, 403, 0])(
    'does not take a %i of the purchases as empty',
    async (status) => {
      const lists: Record<string, object> = { [BUYING[1]]: { fails: status } };
      const { text, has, press, answerAll } = await openHome(false, lists);
      expect(has('Probar de nuevo')).toBe(true);
      expect(text()).not.toContain('No tenés nada pendiente');

      lists[BUYING[1]] = pageOf([purchase(127)]);
      press('Probar de nuevo');
      await answerAll();
      expect(text()).toContain('Tenés 1 cosa para hacer');
    },
  );

  it.each([404, 500])('does not take a %i of the shipments as empty', async (status) => {
    const lists: Record<string, object> = { [BUYING[0]]: { fails: status } };
    const { text, has, press, answerAll } = await openHome(false, lists);
    expect(has('Probar de nuevo')).toBe(true);
    expect(text()).not.toContain('No tenés nada pendiente');

    lists[BUYING[0]] = pageOf([shipment(57)]);
    press('Probar de nuevo');
    await answerAll();
    expect(text()).toContain('Tenés 1 cosa para hacer');
  });
});
