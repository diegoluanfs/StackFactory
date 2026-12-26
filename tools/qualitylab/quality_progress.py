"""Console presentation only; nothing here determines whether a test passes."""
from __future__ import annotations

import os
import re
import shutil
import sys
import time

PHASES = (
    ('preflight', 'Preparacao do projeto'),
    ('automation_self_tests', 'Autotestes da automacao'),
    ('store_material_technical', 'Materiais da loja'),
    ('android_local', 'Build, lint e compliance local'),
    ('emulator_ready', 'Conexao e preparacao do AVD'),
    ('android_release_and_device', 'Testes Android instrumentados'),
    ('installed_debug_artifact', 'Instalacao e integridade dos dois APKs'),
    ('firebase_auth_emulator', 'Firebase Auth Emulator'),
    ('gameplay_regression', 'Regressao de jogabilidade'),
    ('store_debug_capture', 'Capturas de revisao'),
    ('online_demo_and_analytics', 'AdMob demo e Analytics'),
    ('final_integrity', 'Integridade final do codigo'),
)
COMPLIANCE_STEPS = (
    '01-source-diff', '02-static-policy', '03-policy-audit-tests',
    '03b-signed-artifact-validator-tests', '04-debug-unit', '05-release-unit',
    '06-lint', '07-build', '07b-merged-release-policy', '08-dependencies',
    '09-device-preflight', '10-device-regression',
)


def duration(seconds):
    seconds = max(0, int(seconds))
    hours, seconds = divmod(seconds, 3600)
    minutes, seconds = divmod(seconds, 60)
    return f'{hours:02}:{minutes:02}:{seconds:02}' if hours else f'{minutes:02}:{seconds:02}'


def bar(done, total, width=12):
    fill = min(width, max(0, int(width * done / max(1, total))))
    return '[' + '=' * fill + '-' * (width - fill) + ']'


class Progress:
    def __init__(self, live, extended, stream=None, clock=None):
        self.stream = sys.stdout if stream is None else stream
        self.clock = time.monotonic if clock is None else clock
        self.tty = self.stream.isatty()
        self.color = self.tty and 'NO_COLOR' not in os.environ and (
            os.name != 'nt' or bool(os.environ.get('WT_SESSION') or os.environ.get('ANSICON')
                                   or os.environ.get('TERM_PROGRAM')))
        self.phases = tuple((key, label) for key, label in PHASES
                            if live or key != 'online_demo_and_analytics')
        self.goals = (120, 600, 1800) if extended else (120,)
        self.finished_goals = set()
        self.start_time = self.clock()
        self.phase_time = self.start_time
        self.completed = set()
        self.active = None
        self.job_name = None
        self.goal = None
        self.observed = None
        self.observed_at = None
        self.timed_complete = False
        self.substep = None
        self.last_render = None
        self.last_checkpoint = 0
        self.line_width = 0

    def clear(self):
        if self.tty and self.line_width:
            self.stream.write('\r' + ' ' * self.line_width + '\r')
            self.stream.flush()
            self.line_width = 0

    def notice(self, message, tone=None):
        self.clear()
        colors = {'heading': '36', 'ok': '32', 'error': '31', 'attention': '33'}
        if self.color and tone in colors:
            message = f'\x1b[{colors[tone]}m{message}\x1b[0m'
        print(message, file=self.stream, flush=True)

    def begin(self, key):
        self.active = key
        self.phase_time = self.clock()
        self.job_name = None
        self.substep = None
        self.last_render = None
        self.goal = self.observed = self.observed_at = None
        self.timed_complete = False
        self.notice(f'\n[{len(self.completed)+1:02}/{len(self.phases):02}] {dict(self.phases)[key]}', 'heading')
        remaining = self._game_remaining(self.clock())
        if remaining:
            self.notice(f'  Jogo programado restante: ~{duration(remaining)} (mais etapas sem duracao fixa)')
        self.render(force=True)

    def finish(self, passed):
        if passed:
            self.completed.add(self.active)
        label = 'OK' if passed else 'FALHOU'
        self.notice(f'  {label} | etapa {duration(self.clock()-self.phase_time)} | '
                    f'{len(self.completed)}/{len(self.phases)} etapas aprovadas', 'ok' if passed else 'error')
        self.active = None
        self.job_name = None
        self.goal = self.observed = self.observed_at = None
        self.timed_complete = False

    def job(self, title, goal=None):
        self.job_name = title
        self.goal = goal
        self.observed = self.observed_at = None
        self.timed_complete = False
        self.substep = None
        self.last_render = None
        self.last_checkpoint = 0
        self.notice('  > ' + title)
        self.render(force=True)

    def end_job(self, verified_goal=None):
        if verified_goal is not None:
            self.finished_goals.add(verified_goal)
        self.clear()
        self.job_name = None
        self.goal = self.observed = self.observed_at = None
        self.timed_complete = False
        self.substep = None
        self.render(force=True)

    def _timed_observation(self, line, now):
        if self.goal is None:
            return False
        begin = re.fullmatch(r'SF_AUTO TIMED_BEGIN seconds=(\d+)', line)
        progress = re.fullmatch(r'SF_AUTO PROGRESS elapsed=(\d+)s taps=\d+ restarts=\d+ skills=\d+', line)
        counts = re.fullmatch(r'SF_AUTO COUNTS elapsedMs=(\d+) taps=\d+ restarts=\d+ skills=\d+ resumes=\d+', line)
        if begin and int(begin[1]) == self.goal and self.observed is None:
            elapsed = 0
        elif progress:
            elapsed = int(progress[1])
        elif counts and int(counts[1]) >= self.goal * 1000:
            elapsed = self.goal
            self.timed_complete = True
        else:
            return False
        if self.observed is not None and elapsed < self.observed:
            return False
        self.observed = min(self.goal, elapsed)
        self.observed_at = now
        return True

    def tick(self, elapsed, lines):
        # Only known status markers are displayed; all raw output remains in its log.
        now = self.clock()
        changed = False
        for raw in lines:
            line = raw.strip()
            if self.job_name == 'Compliance Android':
                stage = re.fullmatch(r'=== ([-\w]+) ===', line)
                if stage and stage[1] in COMPLIANCE_STEPS:
                    index = COMPLIANCE_STEPS.index(stage[1]) + 1
                    self.substep = f'{index}/{len(COMPLIANCE_STEPS)} {stage[1]}'
                    self.notice('  > Android: ' + self.substep)
                    changed = True
            if self._timed_observation(line, now):
                changed = True
            if (self.job_name == 'returnMenuFromAllExitScenarios' or self.goal is not None) and line == 'SF_AUTO PAUSE_POLICY_SMOKE_OK':
                self.notice('  Politica de pausas: cenarios de retries e cobertura validados.', 'ok')
                changed = True
            if self.goal is not None:
                checkpoint = re.fullmatch(r'SF_AUTO PROGRESS elapsed=(\d+)s taps=(\d+) restarts=(\d+) skills=(\d+)', line)
                if checkpoint and self.observed == int(checkpoint[1]) and self.observed-self.last_checkpoint >= 60:
                    self.last_checkpoint = self.observed
                    self.notice(f'  Jogo {duration(self.observed)}/{duration(self.goal)} | '
                                f'restam ~{duration(self.goal-self.observed)} | '
                                f'{checkpoint[2]} toques | {checkpoint[3]} reinicios')
                    changed = True
                interrupted = re.fullmatch(r'SF_AUTO PAUSE_INTERRUPTED reason=(FINISHED_BEFORE_ACK|SKILL_BEFORE_ACK) count=(\d+) attempt=(\d+)', line)
                resumed = re.fullmatch(r'SF_AUTO RESUME_CONFIRMED count=(\d+)', line)
                if interrupted:
                    reason = 'fim de jogo' if interrupted[1]=='FINISHED_BEFORE_ACK' else 'habilidade'
                    self.notice(f'  Pausa #{interrupted[3]} interrompida por {reason}; '
                                f'{interrupted[2]} interrupcoes registradas (nao contam como sucesso).', 'attention')
                    changed = True
                elif resumed:
                    self.notice(f'  Pausa e retomada confirmadas: {resumed[1]} ciclo(s).', 'ok')
                    changed = True
            if self.job_name == 'returnMenuFromAllExitScenarios' or (self.goal is not None and self.timed_complete):
                detail = None
                if re.fullmatch(r'SF_AUTO EXIT_REQUEST route=(hud|pause|skill|finished)', line):
                    detail = 'Retornando ao menu principal'
                elif re.fullmatch(r'SF_AUTO EXIT_DIALOG_VISIBLE route=(hud|pause|skill)', line):
                    detail = 'Dialogo de saida localizado'
                elif re.fullmatch(r'SF_AUTO EXIT_CONFIRM_TAPPED route=(hud|pause|skill)', line):
                    detail = 'Saida confirmada; aguardando menu'
                elif re.fullmatch(r'SF_AUTO RETURN_MENU_CONFIRMED route=(hud|pause|skill|finished)', line):
                    detail = 'Menu confirmado; verificando resultado'
                elif line == 'SF_AUTO EXIT_FINISHED_PLAYING':
                    detail = 'Jogando ate o fim de jogo'
                elif re.fullmatch(r'SF_AUTO EXIT_FINISHED_REACHED taps=[1-9][0-9]* lifeLosses=[1-9][0-9]* lives=0 skills=[0-9]+', line):
                    detail = 'Fim de jogo observado'
                elif line == 'SF_AUTO EXIT_RESTART_PLAYING':
                    detail = 'Jogando ate o fim para testar reinicio'
                elif re.fullmatch(r'SF_AUTO EXIT_RESTART_REACHED taps=[1-9][0-9]* lifeLosses=[1-9][0-9]* lives=0 skills=[0-9]+', line):
                    detail = 'Fim de jogo observado antes do reinicio'
                elif m:=re.fullmatch(r'SF_AUTO EXIT_DEFEAT_WAIT origin=(finished|restarted) remaining=(\d+)s taps=(\d+)', line):
                    detail = f'Derrota controlada | limite restante: {duration(int(m[2]))} | toques: {m[3]}'
                elif m:=re.fullmatch(r'SF_AUTO EXIT_DEFEAT_PLACEMENT origin=(finished|restarted) taps=(\d+) score=(\d+) lives=(\d+) lifeLosses=(\d+) shieldLosses=(\d+)', line):
                    detail = f'Derrota controlada | vidas: {m[4]} | pontos: {m[3]} | toques: {m[2]}'
                elif m:=re.fullmatch(r'SF_AUTO EXIT_DEFEAT_SKILL origin=(finished|restarted) count=(\d+)', line):
                    detail = f'Habilidade gratuita selecionada ({m[2]}); retomando partida'
                elif m:=re.fullmatch(r'SF_AUTO EXIT_DEFEAT_UNACKNOWLEDGED origin=(finished|restarted) taps=(\d+) consecutive=(\d+)', line):
                    detail = f'Toque sem confirmacao ({m[3]}/3); verificando tabuleiro'
                elif line == 'SF_AUTO EXIT_RESTART_TAPPED':
                    detail = 'Reiniciando partida; validando transicao'
                elif re.fullmatch(r'SF_AUTO EXIT_ROUND_TRIP_CONFIRMED origin=(playing|paused|finished|restarted) route=(hud|pause|finished)', line):
                    detail = ('Saida ativa validada (1/4)' if 'origin=playing' in line else
                              'Saida pausada validada (2/4)' if 'origin=paused' in line else
                              'Saida apos fim de jogo validada (3/4)' if 'origin=finished' in line else
                              'Saida apos reinicio validada (4/4)')
                if detail is not None:
                    self.substep = detail
                    self.notice('  > ' + detail)
                    changed = True
        self.render(force=changed)

    def auth_tick(self, executed, total):
        detail = f'Auth: {executed}/{total} cenarios executados'
        changed = self.substep != detail
        self.substep = detail
        self.render(force=changed)

    def _game_remaining(self, now):
        planned = sum(n for n in self.goals if n not in self.finished_goals)
        if self.goal is not None and self.goal not in self.finished_goals and self.observed is not None:
            # Extrapolate briefly from device progress, never from warm-up or a stalled runner.
            age = max(0, now-self.observed_at)
            estimated = min(self.goal, self.observed + min(age, 15))
            planned -= estimated
        return max(0, planned)

    def render(self, force=False):
        if self.active is None:
            return
        now = self.clock()
        if not force and self.last_render is not None and now-self.last_render < (1 if self.tty else 10):
            return
        self.last_render = now
        total = len(self.phases)
        completed = len(self.completed)
        overall = f'{bar(completed,total,8)} {completed}/{total}'
        elapsed = f'Total {duration(now-self.start_time)} | Etapa {duration(now-self.phase_time)}'
        if self.goal is not None:
            if self.observed is None:
                detail = f'Preparando jogo {duration(self.goal)}'
            elif self.timed_complete:
                detail = self.substep or 'Duracao atingida; validando resultado'
            elif now-self.observed_at > 20:
                detail = f'{bar(self.observed,self.goal,8)} aguardando sinal do jogo'
            else:
                estimate = min(self.goal, self.observed+min(15,now-self.observed_at))
                detail = f'{bar(self.observed,self.goal,8)} {int(100*self.observed/self.goal)}% | falta ~{duration(self.goal-estimate)}'
            line = f'{detail} | {overall} | {elapsed}'
        else:
            detail = self.substep or 'ETA etapa: indeterminado'
            line = f'{overall} | {elapsed} | {detail}'
        # This is a countdown of scheduled timed play, not the remaining build/network/total time.
        if self._game_remaining(now) > 0:
            line += f' | jogo restante ~{duration(self._game_remaining(now))}'
        if self.tty:
            width = max(20, shutil.get_terminal_size((120, 30)).columns-1)
            line = line[:width]
            self.stream.write('\r' + line.ljust(self.line_width))
            self.stream.flush()
            self.line_width = len(line)
        else:
            print(line, file=self.stream, flush=True)
