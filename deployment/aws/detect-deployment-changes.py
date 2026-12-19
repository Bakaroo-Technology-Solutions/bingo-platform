"""Select independently deployable applications from a merged commit's diff."""
import argparse
import os
import re
import subprocess


def affected(paths):
    selected = set()
    for path in paths:
        if path.startswith('bingo-backend/src/main/') or path in {
            'bingo-backend/pom.xml', 'bingo-backend/openapi.json',
        }:
            selected.add('backend')
        elif path.startswith('bingo-admin/'):
            relative = path.removeprefix('bingo-admin/')
            build_inputs = (
                'src/', 'public/',
            )
            root_inputs = {
                'index.html', 'package.json', 'package-lock.json', 'vite.config.ts',
                'tsconfig.json', 'tsconfig.app.json', 'tsconfig.node.json', 'eslint.config.js',
            }
            is_test_path = (
                relative.startswith(('src/test/', 'src/tests/', 'src/__tests__/'))
                or '/__tests__/' in f'/{relative}/'
            )
            if (relative.startswith(build_inputs) and not is_test_path
                    and not re.search(r'(^|/)([^/]*\.)?(test|spec)\.[^/]+$', relative)):
                selected.add('admin')
            elif relative in root_inputs:
                selected.add('admin')
        elif path.startswith('bingo-website/'):
            relative = path.removeprefix('bingo-website/')
            if relative.startswith(('src/', 'public/')):
                selected.add('website')
            elif relative in {'package.json', 'package-lock.json', 'astro.config.mjs', 'tsconfig.json'}:
                selected.add('website')
    return selected


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--target', default='auto', choices=['auto', 'all', 'backend', 'frontend', 'admin', 'website'])
    args = parser.parse_args()
    if args.target == 'auto':
        before = os.environ.get('GITHUB_EVENT_BEFORE', '')
        if before and before.strip('0'):
            # Push events may contain several commits; compare the whole pushed range.
            head = os.environ.get('GITHUB_SHA', 'HEAD')
            diff_range = [before, head]
        else:
            # Local invocations without a push range use the latest first-parent diff.
            diff_range = ['HEAD^1', 'HEAD']
        paths = subprocess.check_output(
            ['git', 'diff', '--name-only', '--no-renames', '-z', *diff_range]
        ).decode().split('\0')
        selected = affected(paths)
    elif args.target == 'all':
        selected = {'backend', 'admin', 'website'}
    elif args.target == 'frontend':
        selected = {'admin', 'website'}
    else:
        selected = {args.target}
    values = {target: str(target in selected).lower() for target in ('backend', 'admin', 'website')}
    values['any'] = str(bool(selected)).lower()
    values['frontend_target'] = 'all' if {'admin', 'website'} <= selected else ('admin' if 'admin' in selected else 'website')
    with open(os.environ['GITHUB_OUTPUT'], 'a') as output:
        for key, value in values.items():
            output.write(f'{key}={value}\n')
    print('Deploy: ' + (', '.join(sorted(selected)) or 'nothing (no application changes)'))


if __name__ == '__main__':
    main()
