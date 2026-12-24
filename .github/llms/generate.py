"""Generates llms.txt and llms-full.txt from the docs (issue #554).

    python .github/llms/generate.py            # writes llms.txt at the repo root
    python .github/llms/generate.py --check    # fails if llms.txt is not up to date (CI)
    python .github/llms/generate.py --full <docs dir> <output file>
                                               # writes llms-full.txt: every page of the nav, in nav order.
                                               # Both paths must be in the repo

llms.txt is .github/llms/template.txt, where {{NAV}} is replaced by the pages of the mkdocs.yml nav, with the
'description' of their front matter, and {{PLUGINS}} by the official plugins of official-plugins.properties.
Run it from the repo root, with PyYAML (installed with the docs dependencies).
"""
import re
import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parents[2]
RAW = 'https://raw.githubusercontent.com/jeka-dev/jeka/master/docs/'
PLUGINS_PROPS = ROOT / 'core/src/main/java/dev/jeka/core/tool/official-plugins.properties'

# Only in the files published online: the guide shipped with JeKa (LlmsGuideMaker.java) always has the right version.
VERSION_NOTE = """**Is JeKa already installed, or used by the project?** Then run `jeka --llms`, or `./jeka --llms` when the project has
this script: it prints the guide of the JeKa version in use, while this online file describes {version}.
If this option is unknown (JeKa before 0.12.1), read on."""


class _Loader(yaml.SafeLoader):
    """Reads mkdocs.yml, ignoring its Python tags (e.g. !!python/name:...)."""


_Loader.add_multi_constructor('tag:yaml.org,2002:python/', lambda loader, suffix, node: None)


def nav():
    return yaml.load((ROOT / 'mkdocs.yml').read_text(), Loader=_Loader)['nav']


def front_matter(text):
    m = re.match(r'---\n(.*?)\n---\n', text, re.S)
    return (yaml.safe_load(m.group(1)) or {}, text[m.end():]) if m else ({}, text)


def description(page, docs_dir):
    meta, _ = front_matter((docs_dir / page).read_text())
    if not meta.get('description'):
        raise SystemExit(f'docs/{page}: no description in its front matter')
    return meta['description']


def walk(items, trail=()):
    """Yields (section trail, title, target) for each page of the nav."""
    for item in items:
        (title, value), = item.items()
        if isinstance(value, list):
            yield from walk(value, trail + (title.strip(),))
        else:
            yield trail, title.strip(), value


def nav_markdown(docs_dir):
    out, current = [], None
    for trail, title, target in walk(nav()):
        section = ': '.join(trail) if trail else 'Home'
        if section != current:
            out += ['', f'## {section}', '']
            current = section
        if target.startswith('http'):
            out.append(f'- [{title}]({target})')
        else:
            out.append(f'- [{title}]({RAW}{target}): {description(target, docs_dir)}')
    return '\n'.join(out).strip() + '\n'


def plugins_markdown():
    props = {}
    for line in PLUGINS_PROPS.read_text().splitlines():
        if line.strip() and not line.startswith('#') and '=' in line:
            key, value = line.split('=', 1)
            name, attr = key.strip().rsplit('.', 1)
            props.setdefault(name, {})[attr] = value.strip()
    lines = []
    for name, p in props.items():
        external = '' if p.get('bundledRelease') == 'true' else ' External plugin, versioned on its own.'
        lines.append(f"- [{name}]({p['url']}): `{p['coordinate']}`. {p['description']}{external}")
    return '\n'.join(lines)


def llms_txt():
    template = (ROOT / '.github/llms/template.txt').read_text()
    online_note = VERSION_NOTE.format(version='the development version')
    # Same check as LlmsGuideMaker.java, for the guide shipped with JeKa
    first_section = re.split(r'^## ', template, flags=re.M)[1]
    if not first_section.startswith('Start here\n') or 'jeka project: scaffold' not in first_section:
        raise SystemExit("template.txt: the first section must be '## Start here', with the scaffold commands.")
    template = template.replace('## Start here\n', f'{online_note}\n\n## Start here\n', 1)
    text = template.replace('{{NAV}}', nav_markdown(ROOT / 'docs')).replace('{{PLUGINS}}', plugins_markdown())
    return re.sub(r'\n{3,}', '\n\n', text)


def llms_full(docs_dir):
    parts = [(ROOT / '.github/llms/template.txt').read_text().split('\n\n')[0].strip(),
             VERSION_NOTE.format(version='the latest release'),
             'The whole JeKa documentation, page after page, in the order of the site navigation.']
    for trail, title, target in walk(nav()):
        if target.startswith('http'):
            continue
        _, body = front_matter((docs_dir / target).read_text())
        parts.append(f'<!-- Page: {" > ".join(trail + (title,))} ({RAW}{target}) -->\n\n{body.strip()}')
    return '\n\n'.join(parts) + '\n'


def path_in_repo(arg):
    path = Path(arg).resolve()
    if not path.is_relative_to(ROOT):
        raise SystemExit(f'{arg}: not in {ROOT}')
    return path


def main(args):
    if args[:1] == ['--full']:
        docs_dir, output = path_in_repo(args[1]), path_in_repo(args[2])
        output.write_text(llms_full(docs_dir))
        return
    target = ROOT / 'llms.txt'
    content = llms_txt()
    if args[:1] == ['--check']:
        if target.read_text() != content:
            raise SystemExit('llms.txt is not up to date: run python .github/llms/generate.py, and commit it.')
        print('llms.txt is up to date.')
        return
    target.write_text(content)


if __name__ == '__main__':
    main(sys.argv[1:])
