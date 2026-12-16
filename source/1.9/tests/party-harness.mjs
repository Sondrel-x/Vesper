// Starts the real wardrobe service on a free localhost port for PartyTest, with Mojang's check faked:
// a name verifies as the uuid derived from it. Prints "port <n>" and runs until stdin closes.
import { createPresence } from '../wardrobe-service/server.mjs';
import { createHash } from 'node:crypto';
const id = name => createHash('md5').update(name.toLowerCase()).digest('hex');
const server = createPresence(async name => id(name));
server.listen(0, '127.0.0.1', () => console.log('port ' + server.address().port));
process.stdin.on('end', () => process.exit(0)); process.stdin.resume();
