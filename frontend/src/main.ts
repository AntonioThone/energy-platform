import { bootstrapApplication } from '@angular/platform-browser';
import { provideZonelessChangeDetection } from '@angular/core';
import { Shell } from './app/shell';

bootstrapApplication(Shell, { providers: [provideZonelessChangeDetection()] })
  .catch(err => console.error(err));
