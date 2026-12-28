"""Runs the program before and after the change in turns and says whether #502's bar is met.

  python3 -I compare.py run <before> <after> [rounds]
  python3 -I compare.py test

Each round is before, after, after, before, and then the same with a copy of the program from
before in the place of the other. Each pair of neighbours gives one ratio. What the copy shows is
the machine alone, so a step is slower only where its median ratio is above the range the copy's
median has (95 %, by resampling the copy's ratios).
"""
import collections, os, random, shutil, statistics, subprocess, sys, tempfile

LEAST_SAVED_WIDE = 600  # bytes for each node


def read(text):
    nodes, size, nanos = {}, {}, {}
    for line in text.splitlines():
        word = line.split()
        if word[:1] == ['nodes']: nodes[word[1]] = int(word[2])
        elif word[:1] == ['bytes']: size[word[1], int(word[2])] = int(word[3])
        elif word[:1] == ['nanos']: nanos[word[1]] = int(word[2])
    if not (nodes and size and nanos): raise SystemExit('the program printed no result:\n' + text)
    return nodes, size, nanos


def per_node(result):
    nodes, size, _ = result
    return {s: (size[s, 10] - size[s, 1]) / 9 / n for s, n in nodes.items()}


def upper(ratios):
    """The top of the range in which 95 % of the medians of these ratios fall."""
    chance = random.Random(502)
    medians = sorted(statistics.median(chance.choices(ratios, k=len(ratios))) for _ in range(4000))
    return medians[int(0.975 * len(medians))]


def judge(before, after, changed, control):
    """The lines to print and the reasons it does not pass."""
    out, no = ['| Shape | Bytes a node before | After | Less |', '|---|---|---|---|'], []
    b, a = per_node(before), per_node(after)
    for shape in b:
        saved = b[shape] - a[shape]
        out.append(f'| {shape} | {b[shape]:.0f} | {a[shape]:.0f} | {saved:.0f} |')
        if shape == 'Wide' and saved < LEAST_SAVED_WIDE: no.append(f'Wide saves {saved:.0f} bytes a node, under {LEAST_SAVED_WIDE}')
        if shape == 'Deep' and saved <= 0: no.append(f'Deep saves nothing ({saved:.0f} bytes a node)')
    out += ['', '| Step | After / before | Same program twice | Its range ends at |', '|---|---|---|---|']
    for step in changed:
        ratio, same, top = statistics.median(changed[step]), statistics.median(control[step]), upper(control[step])
        out.append(f'| {step} | {ratio:.4f} | {same:.4f} | {top:.4f} |')
        if ratio > top: no.append(f'{step} is slower: {ratio:.4f}, and the same program twice ends at {top:.4f}')
    return out, no


def run(before, after, rounds):
    with tempfile.TemporaryDirectory(dir=os.environ.get('RUNNER_TEMP')) as folder:
        twin = os.path.join(folder, 'twin.kexe')
        shutil.copy2(before, twin)
        def once(program):
            done = subprocess.run([os.path.abspath(program)], capture_output=True, text=True, timeout=600)
            if done.returncode: raise SystemExit(f'{program} ended with {done.returncode}\n{done.stdout}\n{done.stderr[-4000:]}')
            return read(done.stdout)
        first = {before: once(before), after: once(after)}  # also reads both from the disk once
        ratios = {after: collections.defaultdict(list), twin: collections.defaultdict(list)}
        for number in range(rounds):
            for other in (after, twin):
                b1, o1, o2, b2 = (once(p)[2] for p in (before, other, other, before))
                for step in b1:
                    ratios[other][step] += [o1[step] / b1[step], o2[step] / b2[step]]
            print(f'round {number + 1} of {rounds}', file=sys.stderr, flush=True)
        out, no = judge(first[before], first[after], ratios[after], ratios[twin])
    print('\n'.join(out) + '\n')
    print('**Not met:** ' + '; '.join(no) if no else '**Met**, as far as this program can say. Ember is measured apart.')
    return 1 if no else 0


def test():
    def result(wide, deep):
        return ({'Wide': 10, 'Deep': 10}, {('Wide', 1): 0, ('Wide', 10): 90 * wide, ('Deep', 1): 5, ('Deep', 10): 5 + 90 * deep}, {'build': 1})
    noise = [0.98, 0.99, 1.0, 1.01, 1.02] * 5
    good = judge(result(2000, 1800), result(1300, 1500), {'build': noise}, {'build': noise})
    assert good[1] == [], good
    assert '| Wide | 2000 | 1300 | 700 |' in good[0], good
    slow = judge(result(2000, 1800), result(1300, 1500), {'build': [r * 1.05 for r in noise]}, {'build': noise})
    assert len(slow[1]) == 1 and slow[1][0].startswith('build is slower'), slow
    small = judge(result(2000, 1800), result(1500, 1800), {'build': noise}, {'build': noise})
    assert len(small[1]) == 2, small
    assert read('nodes A 3\nbytes A 0 7\nother\nnanos s 9\n') == ({'A': 3}, {('A', 0): 7}, {'s': 9})
    print('ok')


if __name__ == '__main__':
    if sys.argv[1:] == ['test']: test()
    elif len(sys.argv) in (4, 5) and sys.argv[1] == 'run': sys.exit(run(sys.argv[2], sys.argv[3], int((sys.argv[4:] or ['12'])[0])))
    else: sys.exit(__doc__)
