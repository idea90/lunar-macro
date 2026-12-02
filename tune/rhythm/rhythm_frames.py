"""Per-frame rhythm analysis of a screen recording (1212x540).
For each lane: the note's top edge (topmost lane-coloured ring pixel above the target ring, on the lane's
centre line), and whether the target ring is pressed (its inside tinted with the lane colour).
usage: tune/.venv/bin/python rhythm_frames.py video.mp4 start_s dur_s > frames.tsv"""
import sys, subprocess, numpy as np
vid, ss, dur = sys.argv[1], float(sys.argv[2]), float(sys.argv[3])
W, H = 1212, 540
LANES = [367, 526, 685, 844]; RING_Y = 414
COLS = [(0x65, 0xFA, 0xFF), (0x88, 0x69, 0xFF), (0xFF, 0xF9, 0xAB), (0xF3, 0x78, 0xC2)]
pts = subprocess.run(['ffprobe', '-v', 'error', '-select_streams', 'v', '-read_intervals', f'{ss}%+{dur}',
                      '-show_entries', 'frame=pts_time', '-of', 'csv=p=0', vid], capture_output=True, text=True).stdout.split()
pts = [float(p) for p in pts if p.strip()]
pts = [p for p in pts if ss <= p <= ss + dur]
p = subprocess.Popen(['ffmpeg', '-v', 'error', '-threads', '1', '-ss', str(ss), '-t', str(dur), '-i', vid, '-fps_mode', 'passthrough',
                      '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-'], stdout=subprocess.PIPE)
i = 0
print('t\t' + '\t'.join(f'top{k}\tpress{k}' for k in range(4)))
while True:
    buf = p.stdout.read(W * H * 3)
    if len(buf) < W * H * 3: break
    a = np.frombuffer(buf, np.uint8).reshape(H, W, 3).astype(int)
    t = pts[i] if i < len(pts) else float('nan'); i += 1
    row = [f'{t:.3f}']
    for k, x in enumerate(LANES):
        col = np.array(COLS[k])
        line = a[60:RING_Y + 50, x - 2:x + 3].mean(1)                 # centre line, y 60..464
        near = np.abs(line - col).max(1) < 60                          # lane-coloured ring pixels
        ys = np.flatnonzero(near) + 60
        above = ys[ys < RING_Y - 52]                                   # above the target ring's top edge
        top = int(above.min()) if len(above) else -1
        inner = a[RING_Y - 22:RING_Y + 23, x - 22:x + 23].reshape(-1, 3).mean(0)   # inside of target ring
        tint = float(np.dot(inner, col) / (np.linalg.norm(col) * 255))
        row += [str(top), f'{tint:.2f}']
    print('\t'.join(row))
