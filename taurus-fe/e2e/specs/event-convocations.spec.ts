import AxeBuilder from '@axe-core/playwright';
import { Browser, Page } from '@playwright/test';
import { Credentials, environmentMissing, expect, expectNoHorizontalOverflow, featureEnabled, Role, signIn, test } from '../fixtures/session';

/**
 * I due strumenti della prova di sezione, separati da una virgola, come si leggono nel catalogo: l'utente del primo
 * tenant ne suona almeno uno ed è il solo socio attivo a suonarli, l'utente esterno nessuno dei due.
 */
const instruments = (process.env['E2E_CONVOCATION_INSTRUMENTS'] ?? '')
    .split(',')
    .map((name) => name.trim())
    .filter((name) => !!name);

const DAY = 24 * 60 * 60 * 1000;

/** «Sono disponibile» e non «Non sono disponibile»: il nome dei pulsanti PrimeNG comincia con l'icona. */
const AVAILABLE = /(?<!non )sono disponibile/i;

/** Data e ora come le scrive il selettore, fra tre giorni: dentro la finestra degli eventi contati dalla dashboard. */
const startDate = (): string => {
    const date = new Date(Date.now() + 3 * DAY);
    const two = (value: number) => String(value).padStart(2, '0');
    return `${two(date.getDate())}-${two(date.getMonth() + 1)}-${date.getFullYear()} 21:00`;
};

/** Entra in una sessione separata: i tre profili lavorano sullo stesso evento, uno dopo l'altro. */
const openSession = async (browser: Browser, user: Credentials, role: Role): Promise<Page> => {
    const context = await browser.newContext({ locale: 'it-IT', timezoneId: 'Europe/Rome' });
    const page = await context.newPage();
    await signIn(page, user, role);
    return page;
};

const chooseInstrument = async (page: Page, name: string): Promise<void> => {
    await page.locator('#convocationInstruments').click();
    const list = page.getByRole('listbox');
    await page.locator('.p-select-overlay').getByRole('searchbox').or(page.locator('.p-select-overlay input[type="text"]')).first().fill(name);
    await list.getByRole('option', { name, exact: true }).click();
    await page.keyboard.press('Escape');
    await expect(list).toHaveCount(0);
};

const createSectionRehearsal = async (page: Page, name: string): Promise<string> => {
    await page.goto('/calendar');
    await page
        .getByRole('button', { name: /nuovo evento/i })
        .first()
        .click();
    const dialog = page.getByRole('dialog');
    await dialog.getByLabel(/^nome/i).fill(name);
    // Il selettore della data legge i tasti, non il valore messo da fill; Tab chiude il calendario.
    await dialog.locator('#startDate').click();
    await dialog.locator('#startDate').pressSequentially(startDate());
    await page.keyboard.press('Tab');
    await dialog.getByText('Convocazione selettiva', { exact: true }).click();
    for (const instrument of instruments) await chooseInstrument(page, instrument);
    await expect(dialog.getByText('1 persona corrisponde ai criteri.')).toBeVisible();

    const created = page.waitForResponse((response) => response.request().method() === 'POST' && new URL(response.url()).pathname === '/api/calendar-events');
    await dialog.getByRole('button', { name: /crea evento/i }).click();
    const response = await created;
    expect(response.ok()).toBe(true);
    return String(((await response.json()) as { id: number }).id);
};

const publish = async (page: Page, eventId: string): Promise<void> => {
    await page.goto(`/calendar/${eventId}`);
    await page.locator('#event-data #state').click();
    await page.getByRole('option', { name: 'Pubblico', exact: true }).click();
    const saved = page.waitForResponse((response) => response.request().method() !== 'GET' && new URL(response.url()).pathname.endsWith(`/calendar-events/${eventId}`));
    await page.getByRole('button', { name: /salva evento/i }).click();
    expect((await saved).ok()).toBe(true);
};

/** Gli eventi che la dashboard conta fra quelli con risposte mancanti. */
const eventsWithMissingAnswers = async (page: Page): Promise<number[]> => {
    const ids = page.waitForResponse((response) => new URL(response.url()).pathname.endsWith('/dashboard/operations/calendar-events'));
    await page.goto('/calendar?attention=missing-availability');
    return (await (await ids).json()) as number[];
};

const remove = async (page: Page, eventId: string): Promise<void> => {
    await page.goto(`/calendar/${eventId}`);
    await page.getByRole('button', { name: /elimina evento/i }).click();
    await page
        .getByRole('alertdialog')
        .getByRole('button', { name: /elimina/i })
        .click();
    await page.waitForURL(/\/calendar$/);
};

/**
 * Una prova di sezione per due strumenti, dal gestore che la crea al socio che risponde. Crea un evento `e2e-sezione-…`
 * e alla fine lo elimina. Risoluzione dei criteri, isolamento fra tenant, serie, conflitti e tempi sono in
 * `ConvocationIT` e `CalendarEventSeriesConvocationIT` del backend.
 */
test.describe('convocazioni agli eventi', () => {
    test.skip(environmentMissing() || instruments.length !== 2, 'Servono due tenant di prova e E2E_CONVOCATION_INSTRUMENTS: vedi e2e/README.md');

    test('convoca due sezioni: avvisa chi è convocato, segna gli altri e conta solo le risposte attese', async ({ page, browser, environment }) => {
        test.setTimeout(150_000);
        const [first] = environment;
        const { admin, user, external } = first.users;
        test.skip(!admin || !user || !external, 'Servono un amministratore, un utente e un utente esterno del primo tenant');
        await signIn(page, admin!, 'admin');
        test.skip(!(await featureEnabled(page, 'eventConvocationsEnabled')), 'Il primo tenant non ha le convocazioni attive');

        const name = `e2e-sezione-${Date.now()}`;
        const eventId = await createSectionRehearsal(page, name);
        try {
            await publish(page, eventId);
            const panel = page.locator('#convocation');
            await expect(panel.getByText('1 convocato: 0 disponibili, 0 non disponibili, 1 senza risposta.')).toBeVisible();
            expect(await eventsWithMissingAnswers(page)).toContain(Number(eventId));

            const member = await openSession(browser, user!, 'user');
            // La notifica passa dalla coda: si aspetta che il servizio la consegni.
            await expect(async () => {
                await member.goto('/');
                await expect(member.getByText(new RegExp(name)).first()).toBeVisible({ timeout: 5_000 });
            }).toPass({ timeout: 60_000 });
            await member.goto(`/calendar/${eventId}`);
            await expect(member.getByText(/^Convocato/).first()).toBeVisible();
            await expect(member.getByText(/sei tra i convocati/i)).toBeVisible();
            await expect(member.locator('#convocation')).toHaveCount(0);
            await member.getByRole('button', { name: AVAILABLE }).click();
            await expect(member.getByRole('button', { name: /annulla risposta/i })).toBeVisible();
            await member.context().close();

            const outsider = await openSession(browser, external!, 'external');
            await outsider.goto(`/calendar/${eventId}`);
            await expect(outsider.getByText('Non convocato', { exact: true })).toBeVisible();
            await expect(outsider.getByRole('button', { name: AVAILABLE })).toBeVisible();
            await outsider.context().close();

            // L'esterno vede l'evento e non ha risposto, ma non è atteso: alla dashboard non manca più nessuno.
            expect(await eventsWithMissingAnswers(page)).not.toContain(Number(eventId));
            await page.goto(`/calendar/${eventId}`);
            await expect(panel.getByText('1 convocato: 1 disponibile, 0 non disponibili, 0 senza risposta.')).toBeVisible();
        } finally {
            await remove(page, eventId);
        }
    });

    test('i riquadri del dettaglio sono accessibili e non scorrono in orizzontale a 320 pixel', async ({ page, environment }) => {
        const [first] = environment;
        test.skip(!first.users.admin, 'Serve un amministratore del primo tenant');
        await signIn(page, first.users.admin!, 'admin');
        test.skip(!(await featureEnabled(page, 'eventConvocationsEnabled')), 'Il primo tenant non ha le convocazioni attive');

        const eventId = await createSectionRehearsal(page, `e2e-sezione-${Date.now()}`);
        try {
            await page.setViewportSize({ width: 320, height: 720 });
            await page.goto(`/calendar/${eventId}`);
            await expect(page.locator('#convocation').getByRole('heading', { name: 'Convocati', exact: true })).toBeVisible();
            await page.waitForLoadState('networkidle');

            await expectNoHorizontalOverflow(page, 320);
            const results = await new AxeBuilder({ page }).include('#convocation').include('#staffing').withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze();
            expect(results.violations).toEqual([]);
        } finally {
            await page.setViewportSize({ width: 1280, height: 900 });
            await remove(page, eventId);
        }
    });
});
