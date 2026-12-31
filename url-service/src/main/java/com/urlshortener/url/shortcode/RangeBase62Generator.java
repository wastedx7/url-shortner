package com.urlshortener.url.shortcode;

import com.urlshortener.url.common.ShortUrlProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class RangeBase62Generator implements ShortCodeGenerator {

    private static final Logger log = LoggerFactory.getLogger(RangeBase62Generator.class);

    private final IdRangeRepository idRangeRepository;
    private final FeistelScrambler scrambler;
    private final String rangeName;
    private final long blockSize;
    private final int minCodeLength;

    private long nextId = 0;
    private long limitExclusive = 0;

    public RangeBase62Generator(IdRangeRepository idRangeRepository, ShortUrlProperties properties) {
        this(
                idRangeRepository,
                new FeistelScrambler(properties.scrambleKey()),
                properties.idRange().name(),
                properties.idRange().blockSize(),
                properties.minCodeLength()
        );
    }

    public RangeBase62Generator(
            IdRangeRepository idRangeRepository,
            FeistelScrambler scrambler,
            String rangeName,
            long blockSize,
            int minCodeLength
    ) {
        this.idRangeRepository = idRangeRepository;
        this.scrambler = scrambler;
        this.rangeName = rangeName;
        this.blockSize = blockSize;
        this.minCodeLength = Math.max(6, minCodeLength);
    }

    @Override
    public GeneratedCode nextCode() {
        long id = allocateNextId();
        long scrambled = scrambler.scramble(id);
        String shortCode = Base62Encoder.encode(scrambled, minCodeLength);
        return new GeneratedCode(id, shortCode);
    }

    private synchronized long allocateNextId() {
        if (nextId >= limitExclusive) {
            IdRangeRepository.IdRange range = idRangeRepository.allocateRange(rangeName, blockSize);
            nextId = range.startInclusive();
            limitExclusive = range.endExclusive();
            log.info("Allocated new ID range [{}, {}) for '{}'", nextId, limitExclusive, rangeName);
        }
        return nextId++;
    }
}
