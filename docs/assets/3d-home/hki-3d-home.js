/*
 * HKI 7 3D home - a small card that shows a 3D model (.glb) with your Home Assistant devices in it.
 *
 * Put this file in the "www" folder of Home Assistant, next to your model. It works on the 3D home
 * page of HKI 7 and as a card on a Home Assistant dashboard (type: custom:hki-3d-home).
 * You do not have to change anything in here: everything is set with the options described in
 * https://jimz011.github.io/android-hki7/guide/3d-home/
 */
const THREE_URL = 'https://esm.sh/three@0.170.0';

/* What a tap does. Everything else opens the device's dialog, as does holding a button. */
const TAP = {
  light: 'toggle', switch: 'toggle', fan: 'toggle', input_boolean: 'toggle', cover: 'toggle', media_player: 'toggle',
  scene: 'turn_on', script: 'turn_on', button: 'press', input_button: 'press',
};
const ICONS = {
  light: '💡', switch: '🔌', fan: '🌀', input_boolean: '🔘', cover: '🪟', media_player: '📺', climate: '🌡️', lock: '🔒',
  camera: '📷', vacuum: '🤖', scene: '🎨', script: '▶️', button: '⏺️', input_button: '⏺️', sensor: '📊', binary_sensor: '🔔',
};
const OFF = ['off', 'closed', 'locked', 'docked', 'idle', 'standby', 'paused', 'not_home', 'unavailable', 'unknown'];

const CSS = `
:host{display:block;position:relative;overflow:hidden;height:var(--hki-3d-height,60vh);color:var(--primary-text-color,#fff);
  background:var(--primary-background-color,#16181d);font:500 13px/1.2 Roboto,sans-serif;user-select:none;-webkit-user-select:none}
canvas{position:absolute;inset:0;touch-action:none;outline:none}
button{font:inherit;color:inherit;border:0;cursor:pointer;touch-action:manipulation;-webkit-tap-highlight-color:transparent;
  background:color-mix(in srgb,var(--card-background-color,#16181d) 82%,transparent);border-radius:999px}
.pins{position:absolute;inset:0;pointer-events:none;overflow:hidden}
.pin{position:absolute;left:0;top:0;display:flex;gap:5px;align-items:center;min-width:40px;min-height:40px;justify-content:center;
  padding:0 9px;pointer-events:auto;box-shadow:0 1px 5px #0006;white-space:nowrap}
.pin.on{background:#ffc53d;color:#1b1b1b}
.pin.gone{opacity:.45}
.views{position:absolute;left:0;right:0;bottom:10px;display:flex;gap:6px;justify-content:safe center;overflow-x:auto;padding:0 10px}
.views button{flex:none;min-height:40px;padding:0 15px}
.views button.on{background:var(--primary-color,#3d7eff);color:#fff}
.note{position:absolute;left:10px;right:10px;top:10px;text-align:center;pointer-events:none;text-shadow:0 1px 3px #000a;white-space:pre-line}`;

class Hki3dHome extends HTMLElement {
  setConfig(config) {
    for (const key of ['devices', 'views']) if (config[key] && !Array.isArray(config[key])) throw new Error(`"${key}" must be a list`);
    for (const device of config.devices || []) if (!/^\w+\.\w+$/.test(device.entity || '')) throw new Error('Every device needs an "entity"');
    this._config = { devices: [], views: [], ...config };
    if (config.height) this.style.setProperty('--hki-3d-height', config.height);
  }

  set hass(hass) { this._hass = hass; this._states(); }
  getCardSize() { return 8; }

  connectedCallback() {
    if (!this.shadowRoot) {
      this.attachShadow({ mode: 'open' }).innerHTML = `<style>${CSS}</style><div class="pins"></div><div class="views"></div><div class="note">Loading…</div>`;
      this._build().catch(error => { console.error(error); this._note(`The model could not be loaded.\n${error.message || error}`); });
    }
    this._observer = new ResizeObserver(() => this._resize()); this._observer.observe(this);
  }
  disconnectedCallback() { this._observer.disconnect(); }

  _note(text) { this.shadowRoot.querySelector('.note').textContent = text; }

  async _build() {
    const [THREE, { OrbitControls }, { GLTFLoader }] = await Promise.all([
      import(THREE_URL), import(`${THREE_URL}/examples/jsm/controls/OrbitControls.js`), import(`${THREE_URL}/examples/jsm/loaders/GLTFLoader.js`)]);
    this._three = THREE;
    const renderer = this._renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true });
    renderer.setPixelRatio(Math.min(devicePixelRatio, 2)); renderer.toneMapping = THREE.ACESFilmicToneMapping;
    this.shadowRoot.prepend(renderer.domElement);
    const scene = this._scene = new THREE.Scene(), brightness = this._config.brightness ?? 1;
    scene.add(new THREE.HemisphereLight(0xffffff, 0x8899aa, 1.6 * brightness));
    const sun = new THREE.DirectionalLight(0xffffff, 1.8 * brightness); sun.position.set(6, 12, 8); scene.add(sun);
    this._camera = new THREE.PerspectiveCamera(45, 1, 0.05, 1000);

    const model = this._model = this._config.model
      ? (await new GLTFLoader().loadAsync(this._config.model)).scene : sampleHouse(THREE);
    scene.add(model); model.updateMatrixWorld(true);
    const box = new THREE.Box3().setFromObject(model);
    this._center = box.getCenter(new THREE.Vector3()); this._size = box.getSize(new THREE.Vector3()).length() || 1;

    const controls = this._controls = new OrbitControls(this._camera, renderer.domElement);
    controls.maxPolarAngle = Math.PI / 2; controls.minDistance = this._size * 0.1; controls.maxDistance = this._size * 3;
    controls.addEventListener('change', () => this._draw());

    this._devices(); this._views(); if (this._config.setup) this._setup();
    this._note(this._config.setup ? 'Tap the model to read a position' : '');
    this._resize(); this._states();
  }

  /* An object by its name in the model; loading a .glb replaces spaces and drops a few characters. */
  _object(name) {
    const plain = this._three.PropertyBinding.sanitizeNodeName(name);
    let found = null; this._model.traverse(o => { if (!found && (o.name === name || o.name === plain || o.userData.name === name)) found = o; });
    if (!found) console.warn(`hki-3d-home: there is no object "${name}" in the model`);
    return found;
  }

  _devices() {
    const THREE = this._three, pins = this.shadowRoot.querySelector('.pins');
    this._pins = this._config.devices.map(device => {
      const object = device.object ? this._object(device.object) : null, domain = device.entity.split('.')[0], at = new THREE.Vector3();
      if (device.position) at.fromArray(device.position);
      else if (object) new THREE.Box3().setFromObject(object).getCenter(at);
      else at.copy(this._center);
      let lamp = null, glow = [];
      if (domain === 'light') {
        lamp = new THREE.PointLight(0xffd9a0, 0, device.range ?? this._size * 0.35, 1.6); lamp.position.copy(at); this._scene.add(lamp);
        /* a copy of the material, or every object that shares it would light up too */
        object?.traverse(o => { if (o.material?.emissive) { o.material = o.material.clone(); glow.push(o.material); } });
      }
      const button = document.createElement('button'); button.className = 'pin'; pins.append(button);
      let hold = 0, held = false;
      button.onpointerdown = () => { held = false; hold = setTimeout(() => { held = true; this._moreInfo(device.entity); }, 500); };
      button.onpointerup = button.onpointerleave = button.onpointercancel = () => clearTimeout(hold);
      button.oncontextmenu = event => event.preventDefault();
      button.onclick = () => { if (!held) this._tap(device.entity, domain); };
      return { device, domain, at, lamp, glow, object, button };
    });
  }

  _tap(entity, domain) {
    const service = TAP[domain]; if (!service) return this._moreInfo(entity);
    this._hass.callService(domain, service, { entity_id: entity }).catch(error => {
      this._note(error.message || 'That did not work'); setTimeout(() => this._note(''), 4000);
    });
  }
  _moreInfo(entityId) { this.dispatchEvent(new CustomEvent('hass-more-info', { bubbles: true, composed: true, detail: { entityId } })); }

  /* Colours the buttons and lamps after the states in Home Assistant. */
  _states() {
    if (!this._pins || !this._hass) return;
    for (const { device, domain, lamp, glow, button } of this._pins) {
      const state = this._hass.states[device.entity], value = state?.state ?? 'unavailable', on = !OFF.includes(value), info = state?.attributes || {};
      const name = device.name || info.friendly_name || device.entity, unit = info.unit_of_measurement;
      const reading = domain === 'climate' ? info.current_temperature : unit ? value : null;
      button.textContent = `${device.icon || ICONS[domain] || '⚙️'}${reading == null ? '' : ` ${reading}${unit ? ` ${unit}` : '°'}`}`;
      button.title = name; button.setAttribute('aria-label', `${name}: ${value}`);
      button.classList.toggle('on', on && domain !== 'sensor' && domain !== 'climate'); button.classList.toggle('gone', value === 'unavailable');
      if (lamp) {
        const level = on ? (info.brightness ?? 255) / 255 : 0, [r, g, b] = info.rgb_color || [255, 217, 160];
        lamp.color.setRGB(r / 255, g / 255, b / 255, this._three.SRGBColorSpace);
        lamp.intensity = level * (device.power ?? this._size * 1.5);
        for (const material of glow) { material.emissive.copy(lamp.color); material.emissiveIntensity = level * 1.5; }
      }
    }
    this._draw();
  }

  _views() {
    const bar = this.shadowRoot.querySelector('.views'), views = this._config.views.length ? this._config.views : [{ name: 'Home' }];
    views.forEach((view, index) => {
      const button = document.createElement('button'); button.textContent = view.name || `View ${index + 1}`;
      button.onclick = () => { bar.querySelectorAll('button').forEach(b => b.classList.toggle('on', b === button)); this._show(view); };
      bar.append(button); if (!index) button.click();
    });
    bar.hidden = views.length < 2; if (bar.hidden) bar.style.display = 'none';
  }

  _show(view) {
    (this._hidden || []).forEach(object => { object.visible = true; });
    this._hidden = (view.hide || []).map(name => this._object(name)).filter(Boolean); this._hidden.forEach(object => { object.visible = false; });
    const target = view.target ? new this._three.Vector3().fromArray(view.target) : this._center, distance = view.distance ?? this._size * 1.05;
    const turn = (view.turn ?? 35) * Math.PI / 180, tilt = Math.max(1, Math.min(90, view.tilt ?? 40)) * Math.PI / 180;
    this._controls.target.copy(target);
    this._camera.position.set(target.x + distance * Math.sin(turn) * Math.cos(tilt), target.y + distance * Math.sin(tilt), target.z + distance * Math.cos(turn) * Math.cos(tilt));
    this._only = view.devices || null; this._controls.update(); this._draw();
  }

  /* "setup": true - a tap on the model shows the position and object name to use in the options. */
  _setup() {
    const ray = new this._three.Raycaster(), canvas = this._renderer.domElement; let down = null;
    canvas.addEventListener('pointerdown', event => { down = [event.clientX, event.clientY]; });
    canvas.addEventListener('click', event => {
      if (!down || Math.hypot(event.clientX - down[0], event.clientY - down[1]) > 6) return;
      const r = canvas.getBoundingClientRect();
      ray.setFromCamera(new this._three.Vector2((event.clientX - r.left) / r.width * 2 - 1, 1 - (event.clientY - r.top) / r.height * 2), this._camera);
      const shown = object => { for (let o = object; o; o = o.parent) if (!o.visible) return false; return true; };
      const hit = ray.intersectObject(this._model, true).find(h => shown(h.object)); if (!hit) return;
      let named = hit.object; while (named.parent && !named.name) named = named.parent;
      this._note(`"position": [${hit.point.toArray().map(v => +v.toFixed(2)).join(', ')}]\n"object": "${named.userData.name || named.name}"`);
    });
  }

  _resize() {
    if (!this._pins || !this.clientWidth || !this.clientHeight) return;
    this._renderer.setSize(this.clientWidth, this.clientHeight);
    /* a tall, narrow screen needs a wider angle to fit the same house */
    this._camera.aspect = this.clientWidth / this.clientHeight; this._camera.fov = Math.min(75, 45 * Math.max(1, 1.25 / this._camera.aspect));
    this._camera.updateProjectionMatrix(); this._draw();
  }

  /* Draws only when something changed, which saves the battery. */
  _draw() {
    if (this._frame || !this._pins) return;
    this._frame = requestAnimationFrame(() => {
      this._frame = 0; this._renderer.render(this._scene, this._camera);
      const point = new this._three.Vector3(), width = this.clientWidth, height = this.clientHeight;
      for (const { device, at, object, button } of this._pins) {
        point.copy(at).project(this._camera);
        let shown = point.z < 1 && (!this._only || this._only.includes(device.entity));
        for (let o = object; o && shown; o = o.parent) shown = o.visible;
        button.style.display = shown ? '' : 'none';
        button.style.transform = `translate(${(point.x + 1) / 2 * width}px,${(1 - point.y) / 2 * height}px) translate(-50%,-50%)`;
      }
    });
  }
}

/* A little house to try the page with, for as long as there is no "model". */
function sampleHouse(THREE) {
  const house = new THREE.Group();
  const block = (name, color, [w, h, d], [x, y, z]) => {
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(w, h, d), new THREE.MeshStandardMaterial({ color, roughness: 0.85 }));
    mesh.name = name; mesh.position.set(x, y, z); house.add(mesh); return mesh;
  };
  block('Garden', 0x6f9a58, [13, 0.1, 10], [0, -0.1, 0]); block('Floor', 0xb98b5e, [8, 0.1, 6], [0, 0, 0]);
  block('WallBack', 0xf1ede4, [8, 2.5, 0.15], [0, 1.3, -3]); block('WallLeft', 0xf1ede4, [0.15, 2.5, 6], [-4, 1.3, 0]);
  block('WallRight', 0xf1ede4, [0.15, 2.5, 6], [4, 1.3, 0]); block('WallMiddle', 0xe4ddd0, [0.12, 2.5, 3.6], [0.8, 1.3, -1.2]);
  block('Sofa', 0x54708c, [2.4, 0.6, 1], [-2.2, 0.35, -2.2]); block('Table', 0x7a5230, [1.5, 0.12, 0.9], [2.4, 0.8, -0.8]);
  block('LampLiving', 0xfff4dd, [0.35, 0.35, 0.35], [-2.2, 2.1, -0.6]); block('LampKitchen', 0xfff4dd, [0.35, 0.35, 0.35], [2.4, 2.1, -0.8]);
  const roof = new THREE.Mesh(new THREE.ConeGeometry(6.5, 2.2, 4), new THREE.MeshStandardMaterial({ color: 0x8c4a3a, roughness: 0.9 }));
  roof.name = 'Roof'; roof.rotation.y = Math.PI / 4; roof.scale.z = 0.78; roof.position.y = 3.65; house.add(roof);
  return house;
}

if (!customElements.get('hki-3d-home')) {
  customElements.define('hki-3d-home', Hki3dHome);
  (window.customCards ||= []).push({ type: 'hki-3d-home', name: 'HKI 7 3D home', description: 'A 3D model of your home with your devices in it' });
}
