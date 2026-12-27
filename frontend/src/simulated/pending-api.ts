import { CODE } from './accounts';
import { forgetEverything, simulatedApi } from './simulated-api';

export const pendingApi = [simulatedApi];

// Always in sight, so that nobody takes this for the real system.
const sign = document.createElement('div');
sign.style.cssText =
  'position:fixed;top:0;right:0;z-index:9;display:flex;gap:8px;align-items:center;padding:2px 10px;' +
  'background:#ffe08a;color:#2b2828;font-size:12px;border-radius:0 0 0 8px';
sign.append(`Datos simulados · código ${CODE}`);
const again = document.createElement('button');
again.textContent = 'Empezar de nuevo';
again.onclick = () => {
  forgetEverything();
  location.assign('/');
};
sign.append(again);
document.body.append(sign);
