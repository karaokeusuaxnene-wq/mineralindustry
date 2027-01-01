# Ad-hoc cross-check: ids registered in Java vs generated assets (run from mod root).
import io, re, json, os, glob

NS = 'mineralindustry'


def reg(fn, pattern):
    s = io.open(fn, encoding='utf-8').read()
    return re.findall(pattern, s)


def main():
    base = 'src/main/java/com/toolkit/mineralindustry/'
    bl = reg(base + 'MineralBlocks.java', r'(?:ore|registerBlock)\(\s*"([a-z0-9_]+)"')
    bl += reg(base + 'MineralFluids.java', r'registerBlock\(\s*"([a-z0-9_]+)"')
    it = reg(base + 'MineralItems.java', r'\breg\(\s*"([a-z0-9_]+)"')
    it += reg(base + 'MineralFluids.java', r'bucket\(\s*"([a-z0-9_]+)"')
    blk_item_count = len(reg(base + 'MineralItems.java', r'= block\(MineralBlocks\.'))
    assets = 'src/main/resources/assets/mineralindustry'
    bs = set(os.path.splitext(os.path.basename(p))[0] for p in glob.glob(assets + '/blockstates/*.json'))
    items = set(os.path.splitext(os.path.basename(p))[0] for p in glob.glob(assets + '/items/*.json'))
    lang = json.load(io.open(assets + '/lang/zh_cn.json', encoding='utf-8'))
    print('blocks java:', len(bl), 'blockstates:', len(bs))
    print(' java-only blocks:', sorted(set(bl) - bs))
    print(' asset-only blocks:', sorted(bs - set(bl)))
    print('items java:', len(it), 'items json:', len(items))
    print(' java-only items:', sorted(set(it) - items))
    print(' asset-only items:', sorted(items - set(it)))
    blk_lang = [b for b in bl if 'block.%s.%s' % (NS, b) in lang]
    print('block lang keys:', len(blk_lang), 'missing:', sorted(set(bl) - set(blk_lang)))
    print('item lang keys missing:', sorted(i for i in it if 'item.%s.%s' % (NS, i) not in lang))
    print('block items in MineralItems:', blk_item_count, '(+3 molten buckets in MineralFluids)')


if __name__ == '__main__':
    main()
