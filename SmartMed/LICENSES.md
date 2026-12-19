# Licences and attribution

## Reference project (MIT)
SmartMed's design was informed by an inspection of **Kitty-Hivens/Pharmacy** (https://github.com/Kitty-Hivens/Pharmacy), a
Spring Boot + Angular pharmacy application, which was supplied with the assignment. Its source was read to understand:

* the FEFO batch-selection rule (batches with stock > 0 that are not expired, ordered by earliest expiry) and the
  "deplete the earliest batch first, then the next" deduction loop;
* `@Version` optimistic locking on inventory rows and the mapping of the resulting exception to HTTP 409;
* transactional stock deduction in a service method;
* JWT authentication with role-based authorisation, and low-stock / expiry monitoring concepts.

SmartMed re-implements those *ideas* for a different stack (MongoDB instead of MariaDB/JPA, React instead of Angular) and adds
the parts the reference does not have (concurrent event engine, idempotency, indexed max-heap scheduler, WebSocket, …).
**No source file of the reference project was copied verbatim.** Nevertheless the MIT licence notice is retained here, as
requested:

```
MIT License

Copyright (c) [2026] [KITTY HIVENS]

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## SmartMed source code
Original work of the SmartMed project team for academic use. The authors should add the licence of their choice
(MIT is compatible with everything used here).

## Third-party components (all used under their own licences; none require payment or API keys)
| Component | Licence |
|---|---|
| Spring Boot, Spring Framework, Spring Security, Spring Data MongoDB, Spring WebSocket | Apache-2.0 |
| MongoDB Java driver | Apache-2.0 |
| MongoDB Community Server 7 (run via Docker/native install; not redistributed here) | SSPL-1.0 |
| jjwt (JSON Web Token) | Apache-2.0 |
| springdoc-openapi | Apache-2.0 |
| Testcontainers, JUnit 5, Mockito, JaCoCo | MIT / EPL-2.0 / MIT / EPL-2.0 |
| React, React DOM, React Router | MIT |
| Axios | MIT |
| Recharts | MIT |
| Vite, @vitejs/plugin-react, Vitest | MIT |
| Tailwind CSS, PostCSS, Autoprefixer | MIT |
| TypeScript | Apache-2.0 |
| Node.js | MIT |

Run `mvn dependency:tree` and `npm ls` for the complete, authoritative transitive list.
