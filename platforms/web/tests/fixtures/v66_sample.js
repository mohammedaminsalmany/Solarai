import { start } from './app.js';

// solar sample module
function greet(name) {
  return 'Hello ' + name;
}
const add = (a, b) => a + b;
class SolarDemo { run() { return greet('Solar'); } }
export { greet, add, SolarDemo };
