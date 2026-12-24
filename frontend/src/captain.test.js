import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { renderRosterUI, transferCaptain } from './main.js';

function draftRosterForCaptain() {
    return {
        id: 'r-101', captainId: 'p-001', mapName: 'Ascent', status: 'DRAFT',
        members: [
            { slot: 1, playerId: 'p-001', playerTag: 'ProGamer#EUW', agentKey: 'jett', roleType: 'CAPTAIN' },
            { slot: 2, playerId: 'p-002', playerTag: 'Tactician#UA', agentKey: 'omen', roleType: 'PLAYER' }
        ],
        _links: {
            self: { href: '/api/v1/rosters/r-101', method: 'GET' },
            add_agent: { href: '/api/v1/rosters/r-101/agents', method: 'POST' },
            transfer_captain: { href: '/api/v1/rosters/r-101/captain', method: 'PUT' },
            lock_in: { href: '/api/v1/rosters/r-101/lock', method: 'POST' }
        }
    };
}

function rosterAfterTransfer() {
    return {
        id: 'r-101', captainId: 'p-002', mapName: 'Ascent', status: 'DRAFT',
        members: [
            { slot: 1, playerId: 'p-001', playerTag: 'ProGamer#EUW', agentKey: 'jett', roleType: 'PLAYER' },
            { slot: 2, playerId: 'p-002', playerTag: 'Tactician#UA', agentKey: 'omen', roleType: 'CAPTAIN' }
        ],
        _links: {
            self: { href: '/api/v1/rosters/r-101', method: 'GET' },
            add_agent: { href: '/api/v1/rosters/r-101/agents', method: 'POST' }
        }
    };
}

function jsonResponse(status, body) {
    return {
        ok: status >= 200 && status < 300,
        status,
        json: async () => body,
        text: async () => JSON.stringify(body)
    };
}

describe('Transfer captain (HATEOAS _links.transfer_captain)', () => {
    let fetchMock;

    beforeEach(() => {
        document.body.innerHTML = `
            <div id="env-mode-badge">Mode: Test</div>
            <div id="auth-box"></div>
            <div id="user-select"></div>
            <div id="roster-header"></div>
            <div id="agents-grid"></div>
            <div id="hateoas-actions"></div>
            <div id="captain-feedback"></div>
        `;
        localStorage.setItem('jwt_token', 'jwt-token-for-ProGamer#EUW');
        fetchMock = vi.fn();
        vi.stubGlobal('fetch', fetchMock);
    });

    afterEach(() => {
        vi.unstubAllGlobals();
        localStorage.clear();
    });

    describe('rendering (Pure View)', () => {
        it('GIVEN _links.transfer_captain THEN renders TRANSFER CAPTAIN button and a select without the current captain', () => {
            renderRosterUI(draftRosterForCaptain());
            const btn = document.getElementById('transfer-captain-btn');
            expect(btn).not.toBeNull();
            expect(btn.textContent).toBe('TRANSFER CAPTAIN');
            const options = Array.from(document.querySelectorAll('#captain-select option')).map(o => o.value);
            expect(options).toEqual(['p-002']);
        });

        it('GIVEN NO _links.transfer_captain THEN does NOT render the transfer control', () => {
            renderRosterUI(rosterAfterTransfer());
            expect(document.getElementById('transfer-captain-btn')).toBeNull();
            expect(document.getElementById('captain-select')).toBeNull();
        });

        it('GIVEN transfer_captain link but captain is the only member THEN no control (nobody to transfer to)', () => {
            const roster = draftRosterForCaptain();
            roster.members = [roster.members[0]];
            renderRosterUI(roster);
            expect(document.getElementById('transfer-captain-btn')).toBeNull();
        });
    });

    describe('200 OK', () => {
        it('WHEN transfer succeeds THEN PUTs to the server link, re-GETs the roster and re-renders with fresh _links', async () => {
            fetchMock
                .mockResolvedValueOnce(jsonResponse(200, null))                // PUT /captain
                .mockResolvedValueOnce(jsonResponse(200, rosterAfterTransfer())); // re-GET self

            const roster = draftRosterForCaptain();
            renderRosterUI(roster);
            const result = await transferCaptain('p-002', roster);

            expect(result.ok).toBe(true);
            expect(result.status).toBe(200);

            const [putUrl, putOptions] = fetchMock.mock.calls[0];
            expect(putUrl.endsWith('/api/v1/rosters/r-101/captain')).toBe(true);
            expect(putOptions.method).toBe('PUT');
            expect(JSON.parse(putOptions.body)).toEqual({ newCaptainId: 'p-002' });
            expect(putOptions.headers['Authorization']).toBe('Bearer jwt-token-for-ProGamer#EUW');
            expect(putOptions.headers['X-Player-Id']).toBeDefined();

            const [getUrl, getOptions] = fetchMock.mock.calls[1];
            expect(getUrl.endsWith('/api/v1/rosters/r-101')).toBe(true);
            expect(getOptions.method).toBe('GET');

            expect(document.getElementById('transfer-captain-btn')).toBeNull();
            expect(document.getElementById('lock-btn')).toBeNull();
            expect(document.getElementById('agents-grid').innerHTML).toMatch(/omen[\s\S]*CAPTAIN/);
            expect(document.getElementById('captain-feedback').textContent).toMatch(/transferred/i);
        });

        it('WHEN user clicks TRANSFER CAPTAIN THEN selected player is sent as newCaptainId', async () => {
            fetchMock
                .mockResolvedValueOnce(jsonResponse(200, null))
                .mockResolvedValueOnce(jsonResponse(200, rosterAfterTransfer()));

            renderRosterUI(draftRosterForCaptain());
            document.getElementById('captain-select').value = 'p-002';
            document.getElementById('transfer-captain-btn').click();

            await vi.waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2));
            expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual({ newCaptainId: 'p-002' });
        });
    });

    describe('API errors', () => {
        it('WHEN 400 Bad Request THEN shows server message and does NOT re-GET', async () => {
            fetchMock.mockResolvedValueOnce(jsonResponse(400, {
                code: 'SELF_CAPTAIN_TRANSFER', message: 'newCaptainId must differ from the current captain ID'
            }));

            const roster = draftRosterForCaptain();
            renderRosterUI(roster);
            const result = await transferCaptain('p-002', roster);

            expect(result.ok).toBe(false);
            expect(result.status).toBe(400);
            expect(result.message).toContain('newCaptainId must differ');
            expect(fetchMock).toHaveBeenCalledTimes(1);
            const feedback = document.getElementById('captain-feedback').textContent;
            expect(feedback).toContain('Invalid captain transfer request');
            expect(document.getElementById('transfer-captain-btn')).not.toBeNull();
        });

        it('WHEN 403 Forbidden THEN shows "only captain" error and re-GETs so stale buttons disappear', async () => {
            fetchMock
                .mockResolvedValueOnce(jsonResponse(403, {
                    code: 'FORBIDDEN_NOT_CAPTAIN', message: 'Only roster captain (p-002) can perform this action'
                }))
                .mockResolvedValueOnce(jsonResponse(200, rosterAfterTransfer()));

            const roster = draftRosterForCaptain();
            renderRosterUI(roster);
            const result = await transferCaptain('p-002', roster);

            expect(result.ok).toBe(false);
            expect(result.status).toBe(403);
            expect(fetchMock).toHaveBeenCalledTimes(2);
            expect(document.getElementById('captain-feedback').textContent)
                .toContain('Only the current captain can transfer captaincy');
            expect(document.getElementById('transfer-captain-btn')).toBeNull();
        });

        it('WHEN 409 Conflict (roster LOCKED/ARCHIVED) THEN shows conflict error and re-GETs the roster', async () => {
            const lockedRoster = { ...rosterAfterTransfer(), captainId: 'p-001', status: 'LOCKED',
                _links: { self: { href: '/api/v1/rosters/r-101', method: 'GET' },
                          unlock: { href: '/api/v1/rosters/r-101/unlock', method: 'POST' } } };
            fetchMock
                .mockResolvedValueOnce(jsonResponse(409, {
                    code: 'ROSTER_NOT_IN_DRAFT', message: 'Cannot transfer captain when roster status is LOCKED'
                }))
                .mockResolvedValueOnce(jsonResponse(200, lockedRoster));

            const roster = draftRosterForCaptain();
            renderRosterUI(roster);
            const result = await transferCaptain('p-002', roster);

            expect(result.ok).toBe(false);
            expect(result.status).toBe(409);
            expect(result.message).toContain('LOCKED');
            expect(fetchMock).toHaveBeenCalledTimes(2);
            expect(document.getElementById('captain-feedback').textContent).toMatch(/LOCKED or ARCHIVED/);
            expect(document.getElementById('transfer-captain-btn')).toBeNull();
            expect(document.getElementById('roster-header').textContent).toContain('LOCKED');
        });

        it('WHEN error body is not JSON THEN still shows a readable status-based message', async () => {
            fetchMock.mockResolvedValueOnce({
                ok: false, status: 400,
                json: async () => { throw new SyntaxError('Unexpected token'); },
                text: async () => 'oops'
            });
            const result = await transferCaptain('p-002', draftRosterForCaptain());
            expect(result.status).toBe(400);
            expect(result.message).toBe('Invalid captain transfer request');
        });

        it('WHEN roster has no transfer_captain link THEN no request is sent at all', async () => {
            const result = await transferCaptain('p-002', rosterAfterTransfer());
            expect(result.ok).toBe(false);
            expect(fetchMock).not.toHaveBeenCalled();
        });
    });
});
