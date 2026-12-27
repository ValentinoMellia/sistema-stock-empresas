import { inputBinding, signal, twoWayBinding } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Field } from './field';

async function createField(help = '', error = '', type: 'text' | 'email' | 'date' = 'text') {
  const value = signal('A-03');
  const errorText = signal(error);
  const fixture = TestBed.createComponent(Field, {
    bindings: [
      inputBinding('label', () => 'Código'),
      inputBinding('help', () => help),
      inputBinding('type', () => type),
      inputBinding('error', errorText),
      twoWayBinding('value', value),
    ],
  });
  await fixture.whenStable();
  const element: HTMLElement = fixture.nativeElement;
  return { fixture, element, value, errorText, box: element.querySelector('input')! };
}

/** What a screen reader says after the name of the field. */
const description = (element: HTMLElement, box: HTMLInputElement) =>
  (box.getAttribute('aria-describedby') ?? '')
    .split(' ')
    .filter((id) => id)
    .map((id) => element.querySelector(`#${id}`)?.textContent?.trim())
    .join(' ');

describe('Field', () => {
  it('has a label tied to its box', async () => {
    const { box } = await createField();

    expect(box.labels?.[0]?.textContent).toContain('Código');
  });

  it('leaves alone a date that is half written', async () => {
    const { box, value } = await createField('', '', 'date');
    // What Chrome does with the 31 of February: it has no value, and writing one erases the rest.
    Object.defineProperty(box, 'validity', { value: { badInput: true } });
    box.value = '';
    box.dispatchEvent(new Event('input'));
    expect(value()).toBe('A-03');

    // Once they leave it, whoever uses the box has to know.
    box.dispatchEvent(new Event('blur'));
    expect(value()).toBe('');
  });

  it('always gives back a mail, also one that the browser does not understand', async () => {
    const { box, value } = await createField('', '', 'email');
    Object.defineProperty(box, 'validity', { value: { badInput: true } });
    box.value = 'ana@ejemplo';
    box.dispatchEvent(new Event('input'));

    expect(value()).toBe('ana@ejemplo');
  });

  it('shows its value and gives back what is typed', async () => {
    const { box, value } = await createField();
    expect(box.value).toBe('A-03');

    box.value = 'B-10';
    box.dispatchEvent(new Event('input'));

    expect(value()).toBe('B-10');
  });

  it('ties the error and the help to the box', async () => {
    const { element, box } = await createField('Como lo tenés en el estante.', 'Ya lo usaste.');

    expect(box.getAttribute('aria-invalid')).toBe('true');
    expect(description(element, box)).toBe('Ya lo usaste. Como lo tenés en el estante.');
  });

  it('stops being wrong when the error goes away', async () => {
    const { fixture, element, box, errorText } = await createField('', 'Ya lo usaste.');

    errorText.set('');
    await fixture.whenStable();

    expect(box.getAttribute('aria-invalid')).toBeNull();
    expect(description(element, box)).toBe('');
  });

  it('can take the focus, to go to the first wrong field', async () => {
    const { fixture, element, box } = await createField();
    document.body.append(element);

    fixture.componentInstance.focus();

    expect(document.activeElement).toBe(box);
  });

  it('gives each field its own box', async () => {
    const first = await createField();
    const second = await createField();

    expect(first.box.id).not.toBe(second.box.id);
  });
});
