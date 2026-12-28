import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal } from '@angular/core';
import type { ChartData, ChartOptions, TooltipItem } from 'chart.js';
import { ChartModule } from 'primeng/chart';
import { AttendanceRow, attendanceRowLabel, formatRate } from '../../module';
import { LayoutService } from '../../service';

/** Altezza di una barra con il suo spazio, e dell'asse, in pixel. */
const ROW_HEIGHT = 28;
const AXIS_HEIGHT = 40;
/** Oltre questa lunghezza un nome uscirebbe dal disegno sugli schermi stretti: l'intero si legge nel riquadro della barra. */
const NAME_LENGTH = 18;

interface ChartTheme {
    font: string;
    bar: string;
    text: string;
    muted: string;
    grid: string;
}

/**
 * Il tasso di presenza delle righe della tabella, a barre. Ripete la tabella, che resta la versione accessibile dei dati:
 * chi non ha eventi con registro non ha un tasso, quindi nemmeno una barra. Chart.js arriva con questo componente, che
 * solo la pagina delle statistiche importa.
 */
@Component({
    selector: 'app-attendance-chart',
    standalone: true,
    imports: [ChartModule],
    templateUrl: './attendance-chart.component.html',
    styleUrl: './attendance-chart.component.scss',
    changeDetection: ChangeDetectionStrategy.Eager
})
export class AttendanceChartComponent {
    readonly rows = input.required<AttendanceRow[]>();
    private readonly layoutService = inject(LayoutService);
    private readonly theme = signal<ChartTheme>({ font: '', bar: '', text: '', muted: '', grid: '' });

    protected readonly bars = computed(() => this.rows().filter((row) => row.indicators.attendanceRate !== null));
    protected readonly missing = computed(() => this.rows().length - this.bars().length);
    protected readonly height = computed(() => `${this.bars().length * ROW_HEIGHT + AXIS_HEIGHT}px`);
    protected readonly data = computed<ChartData<'bar'>>(() => ({
        labels: this.bars().map(attendanceRowLabel),
        datasets: [
            {
                label: 'Tasso di presenza',
                data: this.bars().map((row) => row.indicators.attendanceRate! * 100),
                backgroundColor: this.theme().bar,
                borderRadius: 4,
                borderSkipped: 'start',
                maxBarThickness: 18
            }
        ]
    }));
    protected readonly options = computed<ChartOptions<'bar'>>(() => {
        const { text, muted, grid } = this.theme();
        const font = { family: this.theme().font };
        return {
            indexAxis: 'y',
            maintainAspectRatio: false,
            animation: false,
            interaction: { mode: 'nearest', axis: 'y', intersect: false },
            plugins: { legend: { display: false }, tooltip: { displayColors: false, titleFont: font, bodyFont: font, callbacks: { label: (item) => this.describe(item) } } },
            scales: {
                x: { min: 0, max: 100, border: { display: false }, grid: { color: grid }, ticks: { color: muted, font, maxRotation: 0, stepSize: 25, callback: (value) => `${value}%` } },
                y: { border: { color: grid }, grid: { display: false }, ticks: { color: text, font, autoSkip: false, callback: (_value, index) => shorten(attendanceRowLabel(this.bars()[index])) } }
            }
        };
    });

    constructor() {
        // Il canvas non legge le variabili CSS: colori e carattere si risolvono a ogni cambio di tema o di tinta.
        effect(() => {
            this.layoutService.layoutConfig();
            this.layoutService.transitionComplete();
            this.theme.set({
                font: getComputedStyle(document.body).fontFamily,
                bar: this.resolve('--p-primary-color'),
                text: this.resolve('--p-text-color'),
                muted: this.resolve('--p-text-muted-color'),
                grid: this.resolve('--p-content-border-color')
            });
        });
    }

    protected describe(item: Pick<TooltipItem<'bar'>, 'dataIndex'>): string[] {
        const { attendanceRate, presences, registeredEvents, fewEvents } = this.bars()[item.dataIndex].indicators;
        const lines = [`${formatRate(attendanceRate)}: ${presences} su ${registeredEvents} eventi con registro`];
        return fewEvents ? [...lines, 'Dato poco significativo'] : lines;
    }

    /**
     * I token del tema sono `light-dark(chiaro, scuro)`: il valore usato si legge da un elemento che lo indossa. Sta nel
     * body perché il componente, dentro una scheda, può non essere ancora nel documento.
     */
    private resolve(token: string): string {
        const probe = document.createElement('span');
        probe.style.color = `var(${token})`;
        document.body.appendChild(probe);
        const color = getComputedStyle(probe).color;
        probe.remove();
        return color;
    }
}

function shorten(name: string): string {
    return name.length > NAME_LENGTH ? `${name.slice(0, NAME_LENGTH - 1).trimEnd()}…` : name;
}
