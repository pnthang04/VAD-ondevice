"""Write spoken Vietnamese numbers with digits: "hai mươi lăm phần trăm" becomes "25%".

Only wording that cannot mean anything else is changed. A single digit stays a word, because "năm" is also
"year", "ba" is also "father" and "không" is also "not". Short forms such as "một trăm hai" (120) stay words too.
The Android app contains the same rules in Kotlin and is tested on the same examples.
"""
import re

ONES = {"một": 1, "hai": 2, "ba": 3, "bốn": 4, "tư": 4, "năm": 5, "sáu": 6, "bảy": 7, "bẩy": 7, "tám": 8, "chín": 9}
DIGITS = {**{word: value for word, value in ONES.items() if word != "tư"}, "không": 0}
SCALES = [({"tỷ", "tỉ"}, 10**9), ({"triệu"}, 10**6), ({"nghìn", "ngàn"}, 10**3)]
ZERO = {"linh", "lẻ"}
SCALE_WORDS = {word for words, _ in SCALES for word in words}
CLOCK = {"giờ", "phút", "giây"}
PHONE = 7       # digits read one by one, as in a telephone number


def below_hundred(words, i):
    """(value, next position) of a number from 10 to 99, or None."""
    if words[i] == "mười":
        after = words[i + 1]
        if after == "lăm":
            return 15, i + 2
        # "mười năm" is ten years, and "mười tư" is not used.
        if after in ONES and after not in ("năm", "tư"):
            return 10 + ONES[after], i + 2
        return 10, i + 1
    tens = DIGITS.get(words[i], 0)
    if tens < 2:
        return None
    after = words[i + 1]
    short = {"mốt": 1, "tư": 4, "lăm": 5}
    if after == "mươi":
        last = words[i + 2]
        if last in short:
            return tens * 10 + short[last], i + 3
        if last in ONES and last not in ("năm", "một"):
            return tens * 10 + ONES[last], i + 3
        return tens * 10, i + 2
    # "hai lăm", but not "thứ hai tư".
    if after in short and not (after == "tư" and words[i - 1] == "thứ"):
        return tens * 10 + short[after], i + 2
    return None


def below_thousand(words, i, inner):
    """The same for 1 to 999. "không trăm" is only possible after thousands."""
    digit = DIGITS.get(words[i])
    if digit is not None and words[i + 1] == "trăm" and (digit or inner):
        if words[i + 2] in ZERO and words[i + 3] in ONES:
            return digit * 100 + ONES[words[i + 3]], i + 4
        rest = below_hundred(words, i + 2)
        # "chín trăm bảy tám" is 978.
        if not rest and words[i + 2] in ONES and words[i + 3] in ONES and words[i + 4] not in DIGITS and \
                words[i + 4] not in SCALE_WORDS | {"trăm", "mươi"} and "năm" not in words[i + 2:i + 4]:
            return digit * 100 + ONES[words[i + 2]] * 10 + ONES[words[i + 3]], i + 4
        return (digit * 100 + rest[0], rest[1]) if rest else (digit * 100, i + 2)
    if inner and words[i] in ZERO and words[i + 1] in ONES:
        return ONES[words[i + 1]], i + 2
    return below_hundred(words, i) or ((digit, i + 1) if digit else None)


def whole(words, i):
    """(value, next position) of the longest whole number that starts here, or None when it is not certain."""
    total, at, limit = 0, i, 10**12
    while part := below_thousand(words, at, total > 0):
        value, after = part
        scale = next((size for names, size in SCALES if words[after] in names and size < limit), 1)
        if scale == 1:
            if value < 10 and after == at + 1 and total:
                # "hai nghìn năm" is two thousand years. "hai nghìn hai" is a short form of 2200.
                if words[at] == "năm":
                    break
                return None
            total, at = total + value, after
            break
        total, at, limit = total + value * scale, after + 1, scale
    if at == i or words[at] == "rưỡi" or words[at] in SCALE_WORDS or words[at] == "trăm":
        return None
    # "một trăm hai" is a short form of 120.
    if total >= 100 and words[at] in ONES and words[at] != "năm":
        return None
    return total, at


def written(value, year):
    for size, name in ((10**9, "tỷ"), (10**6, "triệu")):
        if value >= size and value % size == 0:
            return f"{value // size:,} {name}".replace(",", ".")
    return str(value) if year or value < 10_000 else f"{value:,}".replace(",", ".")


def convert(words, i):
    """(text, next position) when a number starts at position i."""
    end = i
    while words[end] in DIGITS:
        end += 1
    if end - i >= PHONE and words[end] not in ("mươi", "trăm", "lăm", "mốt", "tư") and words[end] not in SCALE_WORDS:
        return "".join(str(DIGITS[word]) for word in words[i:end]), end
    # A year read digit by digit.
    if words[i - 1] == "năm" and end - i == 4 and (words[i] == "một" or words[i:i + 2] == ["hai", "không"]):
        return "".join(str(DIGITS[word]) for word in words[i:end]), end
    # "ngày sáu tháng tư"
    if words[i] in ONES and (words[i - 1] == "ngày" and words[i + 1] == "tháng" or
                             words[i - 1] == "tháng" and words[i - 3] == "ngày"):
        return str(ONES[words[i]]), i + 1
    found = whole(words, i) or ((0, i + 1) if words[i] == "không" and words[i + 1] == "phẩy" else None)
    if not found:
        return None
    value, after = found
    text, sure = written(value, words[i - 1] == "năm"), value >= 10
    if words[after] == "phẩy":
        fraction = below_hundred(words, after + 1)
        end = after + 1
        while words[end] in DIGITS:
            end += 1
        if fraction:
            text, after, sure = f"{text},{fraction[0]}", fraction[1], True
        elif end > after + 1:
            text, after, sure = f"{text}," + "".join(str(DIGITS[w]) for w in words[after + 1:end]), end, True
    if words[after] == "phần" and words[after + 1] == "trăm":
        return text + "%", after + 2
    return (text, after) if sure or words[after] in CLOCK else None


def write_numbers(text):
    """Replaces numbers in recognizer output or in punctuated text. A number never crosses a punctuation mark."""
    source = text.split()
    parts = [re.fullmatch(r"(.*?)([,.?!:;]*)", word).groups() for word in source]
    result, i = [], 0
    while i < len(source):
        # The words up to the next mark, with guards so that rules can look around freely.
        end = next((j for j in range(i, len(source)) if parts[j][1]), len(source) - 1) + 1
        before = []
        while len(before) < min(i, 3) and not parts[i - 1 - len(before)][1]:
            before.insert(0, parts[i - 1 - len(before)][0].lower())
        found = convert([core.lower() for core, _ in parts[i:end]] + [""] * 8 + before, 0)
        if found:
            result.append(found[0] + parts[i + found[1] - 1][1])
            i += found[1]
        else:
            result.append(source[i])
            i += 1
    return " ".join(result)
