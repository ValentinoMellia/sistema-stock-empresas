import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Button } from '../ui/button';

/** The first thing a visitor sees. Its buttons to register arrive with that screen (F05). */
@Component({
  selector: 'app-landing',
  imports: [Button, RouterLink],
  templateUrl: './landing.html',
  styleUrl: './landing.css',
})
export class Landing {
  /** The same order, as each of the two companies sees it. */
  protected readonly sides = [
    { company: 'Kiosco Don Pepe', about: 'Le pediste a Distribuidora Norte' },
    { company: 'Distribuidora Norte', about: 'Te pidió Kiosco Don Pepe' },
  ];
}
